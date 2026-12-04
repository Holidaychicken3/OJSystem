package com.ojsystem.client.ui;

import javafx.animation.RotateTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.kordamp.ikonli.feather.Feather;
import org.kordamp.ikonli.javafx.FontIcon;

/** 胶囊状态标签：10% 底色 + 状态色文字 + 图标；判题中图标持续旋转。 */
public final class StatusBadge extends HBox {

    private final Label text = new Label();
    private final FontIcon icon = new FontIcon();
    private RotateTransition spin;

    public StatusBadge(String status) {
        this(status, true);
    }

    public StatusBadge(String status, boolean withIcon) {
        setAlignment(Pos.CENTER_LEFT);
        setSpacing(4);
        setPadding(new Insets(2, 8, 2, 8));
        setStyle("-fx-background-radius: 11;");
        text.setStyle("-fx-font-size: 12px; -fx-font-weight: 500;");
        icon.setIconSize(12);
        if (!withIcon) {
            icon.setVisible(false);
            icon.setManaged(false);
        }
        getChildren().addAll(icon, text);
        setStatus(status);
    }

    public void setStatus(String status) {
        String color = StatusText.color(status);
        text.setText(StatusText.text(status));
        text.setStyle("-fx-font-size: 12px; -fx-font-weight: 500; -fx-text-fill: " + color + ";");
        icon.setIconCode(feather(StatusText.icon(status)));
        icon.setIconColor(Color.web(color));
        setStyle("-fx-background-radius: 11; -fx-background-color: " + fade(color) + ";");
        updateSpin(status);
    }

    private void updateSpin(String status) {
        if (spin != null) {
            spin.stop();
            spin = null;
            icon.setRotate(0);
        }
        if (!StatusText.isJudging(status)) {
            return;
        }
        spin = new RotateTransition(Duration.seconds(1), icon);
        spin.setByAngle(360);
        spin.setCycleCount(RotateTransition.INDEFINITE);
        spin.play();
    }

    private static String fade(String color) {
        Color value = Color.web(color);
        return String.format("rgba(%d,%d,%d,0.10)",
                Math.round(value.getRed() * 255),
                Math.round(value.getGreen() * 255),
                Math.round(value.getBlue() * 255));
    }

    private static Feather feather(String name) {
        return switch (name) {
            case "check" -> Feather.CHECK;
            case "x" -> Feather.X;
            case "clock" -> Feather.CLOCK;
            case "cpu" -> Feather.CPU;
            case "alert-triangle" -> Feather.ALERT_TRIANGLE;
            case "code" -> Feather.CODE;
            case "server" -> Feather.SERVER;
            case "loader" -> Feather.LOADER;
            default -> Feather.MINUS;
        };
    }
}
