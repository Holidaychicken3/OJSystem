package com.ojsystem.server.sse;

import com.ojsystem.common.protocol.ServerEvent;
import com.ojsystem.server.auth.Session;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 进程内事件中心。
 *
 * <p>每个事件分配全局递增序号；按用户保留最近若干条事件，用于客户端携带
 * {@code Last-Event-ID} 重连时补发（FR-C-04.4）。心跳不经过事件中心，
 * 因而不会推进客户端的 Last-Event-ID。</p>
 */
public final class EventHub {

    public static final int DEFAULT_HISTORY_CAPACITY = 100;
    public static final int DEFAULT_QUEUE_CAPACITY = 256;

    private final AtomicLong sequence = new AtomicLong();
    private final ConcurrentHashMap<Long, History> histories = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<Subscription> subscriptions = new CopyOnWriteArrayList<>();
    private final Clock clock;
    private final int historyCapacity;
    private final int queueCapacity;

    public EventHub(Clock clock) {
        this(clock, DEFAULT_HISTORY_CAPACITY, DEFAULT_QUEUE_CAPACITY);
    }

    public EventHub(Clock clock, int historyCapacity, int queueCapacity) {
        this.clock = clock;
        this.historyCapacity = historyCapacity;
        this.queueCapacity = queueCapacity;
    }

    /** 向指定用户推送带序号的事件，返回已分配序号的事件。 */
    public ServerEvent publish(long userId, String type, Map<String, Object> data) {
        ServerEvent event = new ServerEvent(sequence.incrementAndGet(), type, clock.millis(), data);
        History history = histories.computeIfAbsent(userId, key -> new History());
        synchronized (history) {
            history.events.addLast(event);
            while (history.events.size() > historyCapacity) {
                history.floor = history.events.removeFirst().id();
            }
        }
        for (Subscription subscription : subscriptions) {
            if (subscription.userId() == userId && !subscription.isClosed()) {
                if (!subscription.offer(event)) {
                    // 队列满说明客户端消费过慢，断开后由客户端重连带 Last-Event-ID 补发
                    subscription.close();
                }
            }
        }
        return event;
    }

    /**
     * 建立订阅。lastEventId 大于 0 时按需补发；缺口超出保留窗口时下发 RESYNC_REQUIRED。
     */
    public Subscription subscribe(Session session, long lastEventId) {
        Subscription subscription = new Subscription(session, queueCapacity);
        if (lastEventId > 0) {
            List<ServerEvent> replay = new ArrayList<>();
            boolean resyncRequired = false;
            History history = histories.get(session.userId());
            if (history != null) {
                synchronized (history) {
                    if (lastEventId < history.floor) {
                        resyncRequired = true;
                    } else {
                        for (ServerEvent event : history.events) {
                            if (event.id() > lastEventId) {
                                replay.add(event);
                            }
                        }
                    }
                }
            }
            if (resyncRequired) {
                subscription.offer(ServerEvent.control(ServerEvent.RESYNC_REQUIRED, clock.millis(), Map.of()));
            } else {
                replay.forEach(subscription::offer);
            }
        }
        subscriptions.add(subscription);
        return subscription;
    }

    /** 关闭指定令牌的全部连接（注销时使用）。 */
    public void closeToken(String token) {
        for (Subscription subscription : subscriptions) {
            if (subscription.token().equals(token)) {
                subscription.close();
            }
        }
    }

    public void unsubscribe(Subscription subscription) {
        subscription.close();
        subscriptions.remove(subscription);
    }

    public int subscriptionCount() {
        return subscriptions.size();
    }

    /** 事件订阅：一个 SSE 连接对应一个实例。 */
    public static final class Subscription {

        /** 内部唤醒标记，用于在关闭订阅时立即解除 poll 阻塞，不写入客户端。 */
        public static final String CLOSED_TYPE = "__CLOSE__";

        private final Session session;
        private final ArrayBlockingQueue<ServerEvent> queue;
        private volatile boolean closed;

        private Subscription(Session session, int queueCapacity) {
            this.session = session;
            this.queue = new ArrayBlockingQueue<>(queueCapacity);
        }

        public Session session() {
            return session;
        }

        public long userId() {
            return session.userId();
        }

        public String token() {
            return session.token();
        }

        public boolean isClosed() {
            return closed;
        }

        public void close() {
            if (!closed) {
                closed = true;
                queue.offer(new ServerEvent(0, CLOSED_TYPE, 0, Map.of()));
            }
        }

        boolean offer(ServerEvent event) {
            return !closed && queue.offer(event);
        }

        /** 等待下一个事件，超时返回 null。 */
        public ServerEvent poll(long timeoutMillis) throws InterruptedException {
            return queue.poll(timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS);
        }
    }

    private static final class History {
        private final ArrayDeque<ServerEvent> events = new ArrayDeque<>();
        private long floor;
    }
}
