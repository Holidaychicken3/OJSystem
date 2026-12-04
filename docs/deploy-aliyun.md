# 阿里云 ECS 部署命令手册（演示版）

适用：Ubuntu 22.04 LTS，公网 IP `<SERVER_IP>`，服务端 + MySQL + Docker 判题部署在云端，JavaFX 客户端在本地运行。

约定：

- 代码目录：`/opt/ojsystem/OJSystem`
- 服务端口：`8080`
- 数据库：`ojsystem`
- 应用账号：`oj`（不要用 root 跑业务）

> 以下命令均以 `root` 登录服务器后执行。

---

## 0. 安全组（阿里云控制台操作）

| 端口 | 来源 | 用途 |
| --- | --- | --- |
| 22 | 你的公网 IP | SSH 管理 |
| 8080 | 0.0.0.0/0 或演示网络 | 客户端 API / SSE |

不要放行 3306。出站流量保持默认全放行（拉镜像、调用 AI 需要）。

---

## 1. 安装基础环境

```bash
apt update
apt install -y openjdk-17-jdk maven mysql-server curl unzip git

java -version
mvn -version
mysql --version
```

安装 Docker 并拉取判题镜像：

```bash
curl -fsSL https://get.docker.com | sh
systemctl enable --now docker
docker pull eclipse-temurin:17-jdk
docker run --rm hello-world
```

镜像拉取慢时，在 `/etc/docker/daemon.json` 配置阿里云镜像加速地址后执行 `systemctl restart docker`。

---

## 2. 初始化 MySQL

```bash
mysql -u root <<'SQL'
CREATE DATABASE IF NOT EXISTS ojsystem DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS 'oj'@'localhost' IDENTIFIED BY '替换成强密码';
CREATE USER IF NOT EXISTS 'oj'@'127.0.0.1' IDENTIFIED BY '替换成强密码';
GRANT ALL PRIVILEGES ON ojsystem.* TO 'oj'@'localhost';
GRANT ALL PRIVILEGES ON ojsystem.* TO 'oj'@'127.0.0.1';
FLUSH PRIVILEGES;
SQL
```

确认 MySQL 只监听本机：

```bash
ss -lntp | grep 3306
# 期望看到 127.0.0.1:3306，而不是 0.0.0.0:3306
```

---

## 3. 上传代码并建表

本地（Windows PowerShell）：

```powershell
scp -r "<本地项目路径>" root@<SERVER_IP>:/opt/ojsystem/
```

服务器：

```bash
mkdir -p /opt/ojsystem
cd /opt/ojsystem/OJSystem
mysql -u oj -p ojsystem < server/src/main/resources/db/01_schema.sql
```

`02_init_data.sql` 中的账号是禁用占位，不要直接使用；演示账号按第 5 步创建。

---

## 4. 构建服务端

只构建 common + server，避免在服务器上编译 JavaFX 客户端：

```bash
cd /opt/ojsystem/OJSystem
mvn -q -DskipTests -pl server -am install
```

首次构建需要下载依赖，保持网络畅通。

---

## 5. 创建演示账号

客户端登录页已支持自助注册：在账号密码框右下方点击“没有账号？注册”，选择学生/教师，填写学号/工号、班级与密码即可，注册成功后自动登录。

也可以直接在数据库中预置账号。生成密码哈希（PBKDF2-HMAC-SHA256，120000 次迭代，Base64URL）：

```bash
python3 - <<'PY'
import hashlib, base64, os
password = b'替换成登录密码'
salt = os.urandom(16)
dk = hashlib.pbkdf2_hmac('sha256', password, salt, 120000, dklen=32)
enc = lambda b: base64.urlsafe_b64encode(b).decode().rstrip('=')
print(f"pbkdf2_sha256$120000${enc(salt)}${enc(dk)}")
PY
```

把输出填入下面 SQL 的 `password_hash`，按需修改账号、姓名、角色、班级：

```bash
mysql -u oj -p ojsystem <<'SQL'
INSERT INTO app_user
    (account, display_name, password_hash, role, class_name, enabled, created_at, updated_at)
VALUES
    ('T1001', '演示教师', '粘贴教师哈希', 'TEACHER', NULL, 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3)),
    ('20230001', '演示学生', '粘贴学生哈希', 'STUDENT', '计算机2301', 1, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3));
SQL
```

核对：

```bash
mysql -u oj -p -e "SELECT account, role, class_name, enabled FROM ojsystem.app_user;"
```

---

## 6. 配置环境变量

```bash
cat > /etc/ojsystem.env <<'EOF'
MYSQL_HOST=127.0.0.1
MYSQL_PORT=3306
MYSQL_USER=oj
MYSQL_PASSWORD=替换成数据库密码
OJS_DB_NAME=ojsystem
OJS_SESSION_TTL_MINUTES=480
OJS_SSE_HEARTBEAT_SECONDS=10

# 判题
OJS_JUDGE_BACKEND=container
OJS_JUDGE_CONTAINER_IMAGE=eclipse-temurin:17-jdk
OJS_JUDGE_CONCURRENCY=2
OJS_JUDGE_TIME_LIMIT_MS=1000
OJS_JUDGE_MEMORY_LIMIT_MB=256

# AI
OJS_AI_ENABLED=true
OJS_AI_BASE_URL=https://api.deepseek.com
OJS_AI_API_KEY=替换成DeepSeekKey
OJS_AI_MODEL=deepseek-chat
OJS_AI_TIMEOUT_SECONDS=60
EOF
chmod 600 /etc/ojsystem.env
```

---

## 7. 启动服务端

先手工启动一次，确认无报错：

```bash
cd /opt/ojsystem/OJSystem
set -a; . /etc/ojsystem.env; set +a
mvn -pl server exec:java "-Dserver.port=8080"
```

另开一个终端验证：

```bash
curl http://127.0.0.1:8080/api/health
```

返回 200 且 `status` 为 `UP` 即可。按 `Ctrl+C` 停止手工进程，然后配置为系统服务。

### systemd 常驻

```bash
cat > /etc/systemd/system/ojsystem.service <<'EOF'
[Unit]
Description=OJSystem Server
After=network.target mysql.service docker.service

[Service]
Type=simple
WorkingDirectory=/opt/ojsystem/OJSystem
EnvironmentFile=/etc/ojsystem.env
ExecStart=/usr/bin/mvn -pl server exec:java -Dserver.port=8080
Restart=on-failure
RestartSec=5

[Install]
WantedBy=multi-user.target
EOF

systemctl daemon-reload
systemctl enable --now ojsystem
systemctl status ojsystem --no-pager
journalctl -u ojsystem -f
```

---

## 8. 本机运行客户端

在 Windows 开发机执行：

```powershell
cd <本地项目路径>
mvn -pl client javafx:run "-Dojsystem.server.url=http://<SERVER_IP>:8080"
```

或设置环境变量后启动：

```powershell
$env:OJS_SERVER_URL="http://<SERVER_IP>:8080"
mvn -pl client javafx:run
```

---

## 9. 演示前验证清单

```bash
# 外网健康检查（在本地执行）
curl http://<SERVER_IP>:8080/api/health

# 服务器上查看日志
journalctl -u ojsystem -n 100 --no-pager

# 确认判题容器可运行
docker run --rm eclipse-temurin:17-jdk java -version
```

逐项确认：

1. 登录页能打开，教师/学生账号可登录。
2. 教师能创建题目、上传生成器/参考解/校验器并发布（样例见 `samples/a-plus-b`）。
3. 学生能提交代码并收到判题结果。
4. 点击“查看 AI 分析”能返回结果（首次调用较慢）。
5. 讲题队列、教学分析、自查清单页面可正常打开。
6. 提交历史弹窗中的 AI 内容可滚动。

---

## 10. 常见问题

| 现象 | 处理 |
| --- | --- |
| SSH `Connection refused` | 实例未运行或安全组未放行 22 |
| `Permission denied (publickey)` | 控制台重置实例密码或绑定密钥对 |
| `curl` 外网不通、本机通 | 安全组未放行 8080，或系统 ufw 拦截（`ufw allow 8080/tcp`） |
| 服务启动报数据库连接失败 | 检查 `/etc/ojsystem.env`，确认账号 `oj` 可从 127.0.0.1 登录 |
| 判题一直失败 | `docker ps -a` 查看容器；确认镜像已拉取、磁盘空间充足 |
| AI 提示暂不可用 | 检查 `OJS_AI_API_KEY`，在服务器执行 `curl https://api.deepseek.com` 测出站 |
| 页面数据时间不对 | 服务器执行 `timedatectl set-timezone Asia/Shanghai`，并确认时间同步 |

---

## 11. 更新部署

```bash
cd /opt/ojsystem/OJSystem
# 上传新代码后
mvn -q -DskipTests -pl server -am install
systemctl restart ojsystem
```

演示结束后如需释放资源：停止实例 → 释放公网 IP → 退订/释放云盘，避免继续计费。
