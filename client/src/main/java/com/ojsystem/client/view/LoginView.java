package com.ojsystem.client.view;

import com.ojsystem.client.ui.Theme;
import com.ojsystem.common.AppInfo;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextAlignment;
import org.kordamp.ikonli.feather.Feather;
import org.kordamp.ikonli.javafx.FontIcon;

/** 登录页：宽幅卡片，仅异常时提示连接问题；左上角刷新连接。 */
public final class LoginView extends BorderPane {

    public interface Actions {
        void onLogin(String account, String password);

        void onRegister(String role, String account, String className, String password);

        void onReconnect();
    }

    private final Actions actions;
    private final TextField accountField = new TextField();
    private final PasswordField passwordField = new PasswordField();
    private final Button loginButton = new Button("登录");
    private final Label messageLabel = new Label();

    public LoginView(Actions actions) {
        this.actions = actions;
        build();
    }

    private void build() {
        Button refreshButton = new Button();
        FontIcon refreshIcon = new FontIcon(Feather.REFRESH_CW);
        refreshIcon.setIconSize(18);
        refreshIcon.setIconColor(javafx.scene.paint.Color.web(Theme.TEXT_SECONDARY));
        refreshButton.setGraphic(refreshIcon);
        refreshButton.setTooltip(new Tooltip("刷新连接"));
        refreshButton.setStyle("-fx-background-color: transparent; -fx-padding: 6;");
        refreshButton.setOnAction(event -> {
            showMessage("", false);
            actions.onReconnect();
        });
        HBox top = new HBox(refreshButton);
        top.setAlignment(Pos.CENTER_LEFT);
        top.setPadding(new Insets(12));

        Label title = new Label(AppInfo.NAME);
        title.setStyle("-fx-font-size: 28px; -fx-font-weight: bold; -fx-text-fill: "
                + Theme.TEXT_PRIMARY + ";");
        Label subtitle = new Label("编程练习 · 在线判题 · 智能分析");
        subtitle.setStyle("-fx-font-size: 14px; -fx-text-fill: " + Theme.TEXT_SECONDARY + ";");
        Label intro = new Label("使用学号或工号登录，开始练习与教学管理。");
        intro.setWrapText(true);
        intro.setStyle("-fx-font-size: 13px; -fx-text-fill: " + Theme.TEXT_MUTED + ";");

        VBox brand = new VBox(14, title, subtitle, intro);
        brand.setAlignment(Pos.CENTER_LEFT);
        brand.setPrefWidth(360);
        brand.setMaxHeight(Double.MAX_VALUE);
        brand.setPadding(new Insets(12, 28, 12, 12));

        Region divider = new Region();
        divider.setPrefWidth(1);
        divider.setMinWidth(1);
        divider.setStyle("-fx-background-color: " + Theme.BORDER + ";");

        accountField.setPromptText("学号 / 工号");
        accountField.setPrefHeight(38);
        passwordField.setPromptText("密码");
        passwordField.setPrefHeight(38);

        loginButton.setDefaultButton(true);
        loginButton.setMaxWidth(Double.MAX_VALUE);
        loginButton.setPrefHeight(38);
        loginButton.setStyle("-fx-font-size: 14px;");
        loginButton.setOnAction(event -> submit());

        messageLabel.setWrapText(true);
        messageLabel.setTextAlignment(TextAlignment.LEFT);
        messageLabel.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
        messageLabel.setMinHeight(32);

        Hyperlink registerLink = new Hyperlink("没有账号？注册");
        registerLink.setStyle("-fx-text-fill: " + Theme.PRIMARY + "; -fx-font-size: 12px;"
                + " -fx-border-color: transparent; -fx-padding: 0;");
        registerLink.setOnAction(event -> showRegisterDialog());
        HBox registerRow = new HBox(registerLink);
        registerRow.setAlignment(Pos.CENTER_RIGHT);

        Label formTitle = new Label("登录");
        formTitle.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: "
                + Theme.TEXT_PRIMARY + ";");
        VBox form = new VBox(12, formTitle, accountField, passwordField, loginButton, registerRow,
                messageLabel);
        form.setAlignment(Pos.CENTER_LEFT);
        form.setPrefWidth(340);
        form.setMaxWidth(340);
        form.setMaxHeight(Double.MAX_VALUE);
        form.setPadding(new Insets(12));
        VBox.setVgrow(messageLabel, Priority.NEVER);

        HBox card = new HBox(brand, divider, form);
        card.setAlignment(Pos.CENTER);
        card.setMaxWidth(820);
        card.setPadding(new Insets(28));
        card.setStyle("-fx-background-color: " + Theme.SURFACE + "; -fx-background-radius: 12;"
                + " -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.14), 22, 0.05, 0, 6);");

        HBox center = new HBox(card);
        center.setAlignment(Pos.CENTER);

        setTop(top);
        setCenter(center);
        setStyle("-fx-background-color: " + Theme.BACKGROUND + ";");
        setPadding(new Insets(12, 24, 24, 24));
    }

    private void submit() {
        String account = accountField.getText() == null ? "" : accountField.getText().trim();
        String password = passwordField.getText() == null ? "" : passwordField.getText();
        if (account.isEmpty() || password.isEmpty()) {
            showMessage("请输入学号和密码", true);
            return;
        }
        actions.onLogin(account, password);
    }

    /** 注册弹窗：选择用户类型，填写学号/工号、班级与密码。 */
    private void showRegisterDialog() {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("注册账号");
        dialog.setHeaderText("选择用户类型并填写信息");

        ComboBox<String> roleBox = new ComboBox<>();
        roleBox.getItems().addAll("学生", "教师");
        roleBox.getSelectionModel().selectFirst();
        roleBox.setMaxWidth(Double.MAX_VALUE);

        TextField registerAccount = new TextField();
        registerAccount.setPromptText("学号 / 工号");
        TextField registerClass = new TextField();
        registerClass.setPromptText("班级（必填）");
        PasswordField registerPassword = new PasswordField();
        registerPassword.setPromptText("密码（至少 6 位）");

        Label error = new Label();
        error.setWrapText(true);
        error.setMinHeight(18);
        error.setStyle("-fx-text-fill: " + Theme.DANGER + "; -fx-font-size: 12px;");

        roleBox.valueProperty().addListener((observable, oldValue, value) -> {
            boolean student = !"教师".equals(value);
            registerClass.setDisable(!student);
            registerClass.setPromptText(student ? "班级（必填）" : "班级（教师可不填）");
            if (!student) {
                registerClass.clear();
            }
        });

        VBox content = new VBox(8,
                new Label("用户类型"), roleBox,
                new Label("学号 / 工号"), registerAccount,
                new Label("班级"), registerClass,
                new Label("密码"), registerPassword,
                error);
        content.setPadding(new Insets(4));
        content.setPrefWidth(320);
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Button okButton = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        okButton.setText("注册");
        ((Button) dialog.getDialogPane().lookupButton(ButtonType.CANCEL)).setText("取消");
        okButton.addEventFilter(ActionEvent.ACTION, event -> {
            String role = "教师".equals(roleBox.getValue()) ? "TEACHER" : "STUDENT";
            String account = registerAccount.getText() == null
                    ? "" : registerAccount.getText().trim();
            String className = "STUDENT".equals(role) && registerClass.getText() != null
                    ? registerClass.getText().trim() : "";
            String password = registerPassword.getText() == null
                    ? "" : registerPassword.getText();
            if (account.isEmpty() || password.isEmpty()) {
                error.setText("请填写学号/工号和密码");
                event.consume();
                return;
            }
            if ("STUDENT".equals(role) && className.isEmpty()) {
                error.setText("学生注册需填写班级");
                event.consume();
                return;
            }
            if (password.length() < 6) {
                error.setText("密码至少 6 位");
                event.consume();
                return;
            }
            accountField.setText(account);
            passwordField.setText(password);
            actions.onRegister(role, account, className, password);
        });
        Theme.applyToDialog(dialog.getDialogPane());
        dialog.setResizable(true);
        dialog.showAndWait();
    }

    public void setBusy(boolean busy) {
        loginButton.setDisable(busy);
        loginButton.setText(busy ? "登录中…" : "登录");
        accountField.setDisable(busy);
        passwordField.setDisable(busy);
    }

    public void showMessage(String message, boolean error) {
        messageLabel.setText(message == null ? "" : message);
        messageLabel.setStyle(error
                ? "-fx-text-fill: " + Theme.DANGER + "; -fx-font-size: 12px;"
                : "-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
    }

    public void focusAccount() {
        accountField.requestFocus();
    }
}
