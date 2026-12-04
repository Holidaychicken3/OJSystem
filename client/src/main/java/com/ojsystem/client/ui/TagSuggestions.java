package com.ojsystem.client.ui;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javafx.geometry.Side;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;

/**
 * 标签输入联想：按前缀匹配已有标签，输入框下方弹出候选项；
 * 点击候选项或回车选中，教师端无匹配时可新建标签。
 */
public final class TagSuggestions {

    private static final int MAX_ITEMS = 12;

    private TagSuggestions() {
    }

    /**
     * @param candidates  已有标签来源，每次输入时实时读取
     * @param isSelected  已选标签判断，命中的候选不展示
     * @param allowCreate 无匹配时是否允许用当前输入新建标签
     * @param onPick      选中标签后的回调
     */
    public static void install(TextField field, Supplier<Collection<String>> candidates,
                               Predicate<String> isSelected, boolean allowCreate,
                               Consumer<String> onPick) {
        ContextMenu menu = new ContextMenu();
        menu.setAutoHide(true);

        Runnable refresh = () -> {
            String query = field.getText() == null ? "" : field.getText().trim();
            List<MenuItem> items = new ArrayList<>();
            if (!query.isEmpty()) {
                String prefix = query.toLowerCase(Locale.ROOT);
                for (String candidate : candidates.get()) {
                    if (candidate == null || candidate.isBlank() || isSelected.test(candidate)) {
                        continue;
                    }
                    if (candidate.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                        MenuItem item = new MenuItem(candidate);
                        item.setOnAction(event -> pick(field, menu, onPick, candidate));
                        items.add(item);
                        if (items.size() >= MAX_ITEMS) {
                            break;
                        }
                    }
                }
                if (items.isEmpty() && allowCreate) {
                    MenuItem create = new MenuItem("新建标签“" + query + "”");
                    create.setOnAction(event -> pick(field, menu, onPick, query));
                    items.add(create);
                }
            }
            if (items.isEmpty() || !field.isFocused()) {
                menu.hide();
                return;
            }
            menu.getItems().setAll(items);
            if (!menu.isShowing()) {
                menu.show(field, Side.BOTTOM, 0, 0);
            }
        };

        field.textProperty().addListener((observable, oldValue, value) -> refresh.run());
        field.setOnAction(event -> {
            if (!menu.getItems().isEmpty()) {
                menu.getItems().get(0).fire();
                return;
            }
            String query = field.getText() == null ? "" : field.getText().trim();
            if (allowCreate && !query.isEmpty()) {
                pick(field, menu, onPick, query);
            }
        });
        field.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                menu.hide();
            }
        });
    }

    private static void pick(TextField field, ContextMenu menu, Consumer<String> onPick, String tag) {
        menu.hide();
        field.clear();
        onPick.accept(tag);
    }
}
