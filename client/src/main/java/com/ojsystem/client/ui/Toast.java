package com.ojsystem.client.ui;

import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Popup;
import javafx.stage.Window;
import javafx.util.Duration;

/** 顶部浮层提示：成功/警告 3 秒消失，错误需手动关闭。 */
public final class Toast {

    public enum Kind {
        SUCCESS, WARNING, ERROR
    }

    private Toast() {
    }

    public static void show(Node owner, String message, Kind kind) {
        if (owner == null || owner.getScene() == null) {
            return;
        }
        Window window = owner.getScene().getWindow();
        if (window == null) {
            return;
        }
        String color = switch (kind) {
            case SUCCESS -> Theme.SUCCESS;
            case WARNING -> Theme.WARNING;
            case ERROR -> Theme.DANGER;
        };
        Label text = new Label(message);
        text.setWrapText(true);
        text.setMaxWidth(420);
        text.setStyle("-fx-text-fill: white; -fx-font-size: 13px;");
        HBox.setHgrow(text, Priority.ALWAYS);

        HBox card = new HBox(8, text);
        card.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        card.setMinWidth(360);
        card.setPadding(new Insets(10, 14, 10, 14));
        card.setStyle("-fx-background-color: " + color + "; -fx-background-radius: 8;"
                + " -fx-effect: dropshadow(gaussian, rgba(15,23,42,0.18), 12, 0.1, 0, 4);");

        Popup popup = new Popup();
        popup.setAutoFix(true);
        popup.setAutoHide(false);
        if (kind == Kind.ERROR) {
            Button close = new Button("关闭");
            close.setStyle("-fx-background-color: rgba(255,255,255,0.18); -fx-text-fill: white;"
                    + " -fx-font-size: 12px;");
            close.setOnAction(event -> popup.hide());
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            card.getChildren().addAll(spacer, close);
        }
        popup.getContent().add(card);
        popup.show(window, window.getX(), window.getY());
        double width = card.getWidth() > 0 ? card.getWidth() : 360;
        popup.setX(window.getX() + Math.max(0, (window.getWidth() - width) / 2));
        popup.setY(window.getY() + 72);
        if (kind != Kind.ERROR) {
            PauseTransition pause = new PauseTransition(Duration.seconds(3));
            pause.setOnFinished(event -> popup.hide());
            pause.play();
        }
    }
}
