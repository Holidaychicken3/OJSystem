package com.ojsystem.client.ui;

import javafx.application.Platform;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.control.TextArea;

/** 只读但可选中复制的文本区域，外观与普通标签一致，高度随内容自动伸缩。 */
public final class SelectableText extends TextArea {

    private final double fontSize;

    public SelectableText(double fontSize) {
        this.fontSize = fontSize;
        setEditable(false);
        setWrapText(true);
        setFocusTraversable(false);
        setPrefRowCount(1);
        getStyleClass().add("selectable-text");
        setStyle("-fx-background-color: transparent; -fx-background-insets: 0;"
                + " -fx-padding: 0; -fx-control-inner-background: transparent;"
                + " -fx-text-fill: " + Theme.TEXT_PRIMARY + ";"
                + " -fx-font-size: " + fontSize + "px;"
                + " -fx-border-width: 0; -fx-background-radius: 0;"
                + " -fx-focus-color: transparent; -fx-faint-focus-color: transparent;");
        textProperty().addListener((observable, oldText, newText) -> requestHeightUpdate());
        widthProperty().addListener((observable, oldWidth, newWidth) -> updateHeight());
    }

    private void requestHeightUpdate() {
        Platform.runLater(this::updateHeight);
    }

    private void updateHeight() {
        double available = Math.max(40, getWidth() - 8);
        Text measure = new Text(getText() == null ? "" : getText());
        measure.setFont(Font.font("Microsoft YaHei", fontSize));
        measure.setWrappingWidth(available);
        double height = Math.ceil(measure.getLayoutBounds().getHeight()) + 6;
        setMinHeight(height);
        setPrefHeight(height);
        setMaxHeight(height);
    }
}
