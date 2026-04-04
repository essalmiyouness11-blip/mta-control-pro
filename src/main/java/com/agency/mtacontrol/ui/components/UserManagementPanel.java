package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.security.*;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Comprehensive User Management Panel for administrators.
 * Provides interface for:
 * - Viewing current session info
 * - Creating new licenses
 * - Viewing audit logs
 * - Managing public key distribution
 */
public class UserManagementPanel extends Dialog<Void> {

    private static final Logger log = LoggerFactory.getLogger(UserManagementPanel.class);

    private static final String COLOR_PRIMARY = AppTheme.PRIMARY;
    private static final String COLOR_ERROR = AppTheme.DANGER;
    private static final String COLOR_WARNING = AppTheme.WARNING;
    private static final String COLOR_MUTED = AppTheme.NEUTRAL;

    private final Path dataDirectory;
    private final LicenseManager licenseManager;
    private final Window owner;

    // UI Components
    private TabPane tabPane;
    private TableView<AuditLogger.AuditEntry> auditTable;
    private ObservableList<AuditLogger.AuditEntry> auditEntries;

    public UserManagementPanel(Window owner, Path dataDirectory) {
        this.owner = owner;
        this.dataDirectory = dataDirectory;
        this.licenseManager = LicenseManager.getInstance(dataDirectory);

        initOwner(owner);
        setTitle("User & Security Management");
        getDialogPane().setPrefWidth(900);
        getDialogPane().setPrefHeight(650);
        getDialogPane().setStyle("-fx-background-color: #f5f7fa;");

        setHeaderText(null);
        setGraphic(null);

        VBox content = new VBox(0);
        content.setStyle("-fx-background-color: #f5f7fa;");

        // Header
        content.getChildren().add(createHeader());

        // Tab pane
        tabPane = new TabPane();
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabPane.getTabs().addAll(
                createSessionTab(),
                createLicenseManagementTab(),
                createAuditLogTab(),
                createSecuritySettingsTab()
        );
        VBox.setVgrow(tabPane, Priority.ALWAYS);
        content.getChildren().add(tabPane);

        getDialogPane().setContent(content);
        getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
    }

    private HBox createHeader() {
        HBox header = new HBox(16);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(20, 24, 20, 24));
        header.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; -fx-border-color: " + AppTheme.border() + "; -fx-border-width: 0 0 1 0;");

        FontIcon icon = new FontIcon(FontAwesomeSolid.USER_SHIELD);
        icon.setIconSize(28);
        icon.setIconColor(Color.web(AppTheme.PRIMARY));

        VBox headerText = new VBox(4);
        Label title = new Label("User & Security Management");
        title.setStyle("-fx-font-size: 20px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");
        Label subtitle = new Label("Manage users, licenses, and security settings");
        subtitle.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        headerText.getChildren().addAll(title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Current user badge
        UserSession session = UserSession.getInstance();
        if (session.isAuthenticated()) {
            VBox userBadge = new VBox(2);
            userBadge.setAlignment(Pos.CENTER_RIGHT);

            Label userLabel = new Label(session.getDisplayName());
            userLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

            Label roleLabel = new Label(session.getRole().getDisplayName());
            roleLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

            userBadge.getChildren().addAll(userLabel, roleLabel);
            header.getChildren().addAll(icon, headerText, spacer, userBadge);
        } else {
            header.getChildren().addAll(icon, headerText, spacer);
        }

        return header;
    }

    private Tab createSessionTab() {
        Tab tab = new Tab("Current Session");
        tab.setGraphic(createTabIcon(FontAwesomeSolid.USER));

        VBox content = new VBox(20);
        content.setPadding(new Insets(24));

        UserSession session = UserSession.getInstance();

        // Session info card
        VBox sessionCard = createCard("Session Information", FontAwesomeSolid.ID_BADGE);

        GridPane grid = new GridPane();
        grid.setHgap(24);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));

        int row = 0;
        addInfoRow(grid, row++, "Username:", session.getUsername());
        addInfoRow(grid, row++, "Display Name:", session.getDisplayName());
        addInfoRow(grid, row++, "Role:", session.getRole().getDisplayName());
        addInfoRow(grid, row++, "Session ID:", session.getSessionId() != null ?
                session.getSessionId().substring(0, 8) + "..." : "N/A");
        addInfoRow(grid, row++, "Session Duration:", session.getSessionDuration());
        addInfoRow(grid, row++, "Machine ID:", LicenseManager.getMachineId());

        sessionCard.getChildren().add(grid);
        content.getChildren().add(sessionCard);

        // License info card
        UserLicense license = session.getCurrentLicense();
        if (license != null) {
            VBox licenseCard = createCard("License Information", FontAwesomeSolid.KEY);

            GridPane licenseGrid = new GridPane();
            licenseGrid.setHgap(24);
            licenseGrid.setVgap(12);
            licenseGrid.setPadding(new Insets(16));

            row = 0;
            addInfoRow(licenseGrid, row++, "License ID:", license.getLicenseId().substring(0, 8) + "...");
            addInfoRow(licenseGrid, row++, "Issued By:", license.getIssuer() != null ? license.getIssuer() : "Unknown");
            addInfoRow(licenseGrid, row++, "Issued At:", license.getIssuedAt() != null ?
                    LocalDateTime.ofInstant(license.getIssuedAt(), java.time.ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) : "N/A");
            addInfoRow(licenseGrid, row++, "Expires:", license.getExpirationInfo());
            addInfoRow(licenseGrid, row++, "Signature:", license.isSignatureValid() ? "✓ Valid" : "✗ Invalid");

            // Expiration warning
            if (license.getDaysUntilExpiration() <= 30 && license.getDaysUntilExpiration() > 0) {
                HBox warningBox = new HBox(8);
                warningBox.setAlignment(Pos.CENTER_LEFT);
                warningBox.setPadding(new Insets(8));
                warningBox.setStyle("-fx-background-color: #fff3cd; -fx-background-radius: 4;");

                FontIcon warnIcon = new FontIcon(FontAwesomeSolid.EXCLAMATION_TRIANGLE);
                warnIcon.setIconColor(Color.web(COLOR_WARNING));

                Label warnLabel = new Label("License expires in " + license.getDaysUntilExpiration() + " days");
                warnLabel.setStyle("-fx-text-fill: #856404;");

                warningBox.getChildren().addAll(warnIcon, warnLabel);
                licenseGrid.add(warningBox, 0, row++, 2, 1);
            }

            licenseCard.getChildren().add(licenseGrid);
            content.getChildren().add(licenseCard);
        }

        // Permissions card
        VBox permsCard = createCard("Effective Permissions", FontAwesomeSolid.CHECK_DOUBLE);

        FlowPane permsFlow = new FlowPane(8, 8);
        permsFlow.setPadding(new Insets(16));

        for (Permission perm : session.getEffectivePermissions()) {
            Label permLabel = new Label(perm.getDisplayName());
            permLabel.setStyle("-fx-background-color: #e8f4fd; -fx-text-fill: " + COLOR_PRIMARY + "; " +
                    "-fx-padding: 4 10; -fx-background-radius: 12; -fx-font-size: 11px;");
            permLabel.setTooltip(new Tooltip(perm.getCode() + "\n" + perm.getDescription()));
            permsFlow.getChildren().add(permLabel);
        }

        if (permsFlow.getChildren().isEmpty()) {
            Label noPerms = new Label("No permissions");
            noPerms.setStyle("-fx-text-fill: " + COLOR_MUTED + ";");
            permsFlow.getChildren().add(noPerms);
        }

        permsCard.getChildren().add(permsFlow);
        content.getChildren().add(permsCard);

        // Logout button
        HBox buttonBar = new HBox(16);
        buttonBar.setAlignment(Pos.CENTER_RIGHT);
        buttonBar.setPadding(new Insets(16, 0, 0, 0));

        Button logoutBtn = new Button("Sign Out");
        logoutBtn.setStyle("-fx-background-color: " + COLOR_ERROR + "; -fx-text-fill: white; " +
                "-fx-padding: 10 24; -fx-background-radius: 6;");
        FontIcon logoutIcon = new FontIcon(FontAwesomeSolid.SIGN_OUT_ALT);
        logoutIcon.setIconColor(Color.WHITE);
        logoutBtn.setGraphic(logoutIcon);
        logoutBtn.setOnAction(e -> {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setTitle("Sign Out");
            confirm.setHeaderText("Sign out of MTA Control Center?");
            confirm.setContentText("You will need to login again to continue.");
            confirm.initOwner(owner);
            confirm.showAndWait().ifPresent(response -> {
                if (response == ButtonType.OK) {
                    UserSession.getInstance().endSession();
                    close();
                    ToastNotification.info("Signed out successfully");
                }
            });
        });

        buttonBar.getChildren().add(logoutBtn);
        content.getChildren().add(buttonBar);

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent;");
        tab.setContent(scrollPane);

        return tab;
    }

    private Tab createLicenseManagementTab() {
        Tab tab = new Tab("License Management");
        tab.setGraphic(createTabIcon(FontAwesomeSolid.ID_CARD));

        VBox content = new VBox(20);
        content.setPadding(new Insets(24));

        // Only show if user can manage licenses
        if (!UserSession.getInstance().hasPermission(Permission.USERS_MANAGE)) {
            Label noAccess = new Label("You don't have permission to manage licenses.");
            noAccess.setStyle("-fx-text-fill: " + COLOR_MUTED + "; -fx-font-size: 14px;");
            content.getChildren().add(noAccess);
            tab.setContent(content);
            return tab;
        }

        // Create license card
        VBox createCard = createCard("Create New License", FontAwesomeSolid.PLUS_CIRCLE);

        Label createDesc = new Label("Generate a signed license file for a new user.");
        createDesc.setStyle("-fx-text-fill: " + COLOR_MUTED + ";");

        Button createBtn = new Button("Create License");
        createBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white; " +
                "-fx-padding: 10 24; -fx-background-radius: 6;");
        FontIcon createIcon = new FontIcon(FontAwesomeSolid.KEY);
        createIcon.setIconColor(Color.WHITE);
        createBtn.setGraphic(createIcon);
        createBtn.setOnAction(e -> {
            // Show password dialog first
            TextInputDialog pwdDialog = new TextInputDialog();
            pwdDialog.setTitle("Master Password");
            pwdDialog.setHeaderText("Enter master password to sign licenses");
            pwdDialog.setContentText("Password:");
            pwdDialog.initOwner(owner);

            // Make it a password field
            pwdDialog.getEditor().setPromptText("Master password");

            pwdDialog.showAndWait().ifPresent(password -> {
                try {
                    LicenseGeneratorDialog.showDialog(owner, dataDirectory, password);
                } catch (Exception ex) {
                    ToastNotification.error("Failed to open license generator: " + ex.getMessage());
                }
            });
        });

        HBox createBtnBox = new HBox(createBtn);
        createBtnBox.setPadding(new Insets(12, 0, 0, 0));

        createCard.getChildren().addAll(createDesc, createBtnBox);
        content.getChildren().add(createCard);

        // Public key distribution card
        VBox keyCard = createCard("Public Key Distribution", FontAwesomeSolid.SHARE_ALT);

        Label keyDesc = new Label("Share this public key with client machines during their setup.\n" +
                "They will use it to verify license files.");
        keyDesc.setStyle("-fx-text-fill: " + COLOR_MUTED + ";");
        keyDesc.setWrapText(true);

        TextArea keyArea = new TextArea();
        keyArea.setEditable(false);
        keyArea.setPrefHeight(80);
        keyArea.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");

        String publicKey = licenseManager.exportPublicKey();
        keyArea.setText(publicKey != null ? publicKey : "Public key not available");

        HBox keyButtons = new HBox(12);
        keyButtons.setPadding(new Insets(12, 0, 0, 0));

        Button copyKeyBtn = new Button("Copy to Clipboard");
        copyKeyBtn.setOnAction(e -> {
            if (publicKey != null) {
                javafx.scene.input.ClipboardContent clipContent = new javafx.scene.input.ClipboardContent();
                clipContent.putString(publicKey);
                javafx.scene.input.Clipboard.getSystemClipboard().setContent(clipContent);
                ToastNotification.success("Public key copied");
            }
        });

        Button saveKeyBtn = new Button("Save to File");
        saveKeyBtn.setOnAction(e -> {
            if (publicKey != null) {
                FileChooser fileChooser = new FileChooser();
                fileChooser.setTitle("Save Public Key");
                fileChooser.setInitialFileName("mta-public.key");
                File file = fileChooser.showSaveDialog(owner);
                if (file != null) {
                    try {
                        Files.writeString(file.toPath(), publicKey);
                        ToastNotification.success("Public key saved");
                    } catch (Exception ex) {
                        ToastNotification.error("Failed to save: " + ex.getMessage());
                    }
                }
            }
        });

        keyButtons.getChildren().addAll(copyKeyBtn, saveKeyBtn);

        keyCard.getChildren().addAll(keyDesc, keyArea, keyButtons);
        content.getChildren().add(keyCard);

        // Existing licenses card
        VBox existingCard = createCard("License Files", FontAwesomeSolid.FOLDER_OPEN);

        Label existingDesc = new Label("License files in the data directory:");
        existingDesc.setStyle("-fx-text-fill: " + COLOR_MUTED + ";");

        VBox licenseList = new VBox(8);
        licenseList.setPadding(new Insets(12, 0, 0, 0));

        try {
            List<Path> licenseFiles = Files.list(dataDirectory)
                    .filter(p -> p.toString().endsWith(LicenseManager.LICENSE_EXTENSION))
                    .collect(Collectors.toList());

            if (licenseFiles.isEmpty()) {
                Label noFiles = new Label("No license files found");
                noFiles.setStyle("-fx-text-fill: " + COLOR_MUTED + ";");
                licenseList.getChildren().add(noFiles);
            } else {
                for (Path file : licenseFiles) {
                    HBox fileRow = new HBox(12);
                    fileRow.setAlignment(Pos.CENTER_LEFT);
                    fileRow.setPadding(new Insets(8));
                    fileRow.setStyle("-fx-background-color: #f8f9fa; -fx-background-radius: 4;");

                    FontIcon fileIcon = new FontIcon(FontAwesomeSolid.FILE_ALT);
                    fileIcon.setIconColor(Color.web(COLOR_PRIMARY));

                    Label fileName = new Label(file.getFileName().toString());
                    fileName.setStyle("-fx-font-weight: bold;");

                    Region fileSpacer = new Region();
                    HBox.setHgrow(fileSpacer, Priority.ALWAYS);

                    Button viewBtn = new Button("View");
                    viewBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: " + COLOR_PRIMARY + ";");
                    viewBtn.setOnAction(e -> viewLicenseFile(file));

                    fileRow.getChildren().addAll(fileIcon, fileName, fileSpacer, viewBtn);
                    licenseList.getChildren().add(fileRow);
                }
            }
        } catch (Exception e) {
            Label errorLabel = new Label("Error listing files: " + e.getMessage());
            errorLabel.setStyle("-fx-text-fill: " + COLOR_ERROR + ";");
            licenseList.getChildren().add(errorLabel);
        }

        existingCard.getChildren().addAll(existingDesc, licenseList);
        content.getChildren().add(existingCard);

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent;");
        tab.setContent(scrollPane);

        return tab;
    }

    private Tab createAuditLogTab() {
        Tab tab = new Tab("Audit Log");
        tab.setGraphic(createTabIcon(FontAwesomeSolid.HISTORY));

        VBox content = new VBox(16);
        content.setPadding(new Insets(24));

        // Check permission
        if (!UserSession.getInstance().hasPermission(Permission.USERS_AUDIT)) {
            Label noAccess = new Label("You don't have permission to view audit logs.");
            noAccess.setStyle("-fx-text-fill: " + COLOR_MUTED + "; -fx-font-size: 14px;");
            content.getChildren().add(noAccess);
            tab.setContent(content);
            return tab;
        }

        // Filter toolbar
        HBox toolbar = new HBox(16);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        Label dateLabel = new Label("Date:");
        DatePicker datePicker = new DatePicker(LocalDateTime.now().toLocalDate());

        Button loadBtn = new Button("Load");
        loadBtn.setStyle("-fx-background-color: " + COLOR_PRIMARY + "; -fx-text-fill: white;");
        loadBtn.setOnAction(e -> loadAuditLog(datePicker.getValue().atStartOfDay()));

        Button refreshBtn = new Button("Refresh");
        refreshBtn.setOnAction(e -> loadAuditLog(datePicker.getValue().atStartOfDay()));

        Region toolbarSpacer = new Region();
        HBox.setHgrow(toolbarSpacer, Priority.ALWAYS);

        Button exportBtn = new Button("Export");
        exportBtn.setOnAction(e -> exportAuditLog());

        toolbar.getChildren().addAll(dateLabel, datePicker, loadBtn, refreshBtn, toolbarSpacer, exportBtn);
        content.getChildren().add(toolbar);

        // Audit table
        auditEntries = FXCollections.observableArrayList();
        auditTable = new TableView<>(auditEntries);
        auditTable.setPlaceholder(new Label("No audit entries"));
        VBox.setVgrow(auditTable, Priority.ALWAYS);

        TableColumn<AuditLogger.AuditEntry, String> timeCol = new TableColumn<>("Time");
        timeCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getTimestampFormatted()));
        timeCol.setPrefWidth(150);

        TableColumn<AuditLogger.AuditEntry, String> userCol = new TableColumn<>("User");
        userCol.setCellValueFactory(new PropertyValueFactory<>("username"));
        userCol.setPrefWidth(120);

        TableColumn<AuditLogger.AuditEntry, String> actionCol = new TableColumn<>("Action");
        actionCol.setCellValueFactory(new PropertyValueFactory<>("actionDisplay"));
        actionCol.setPrefWidth(150);

        TableColumn<AuditLogger.AuditEntry, String> detailsCol = new TableColumn<>("Details");
        detailsCol.setCellValueFactory(new PropertyValueFactory<>("details"));
        detailsCol.setPrefWidth(350);

        auditTable.getColumns().add(timeCol);
        auditTable.getColumns().add(userCol);
        auditTable.getColumns().add(actionCol);
        auditTable.getColumns().add(detailsCol);
        content.getChildren().add(auditTable);

        // Load today's log
        loadAuditLog(LocalDateTime.now());

        tab.setContent(content);
        return tab;
    }

    private Tab createSecuritySettingsTab() {
        Tab tab = new Tab("Security Settings");
        tab.setGraphic(createTabIcon(FontAwesomeSolid.SHIELD_ALT));

        VBox content = new VBox(20);
        content.setPadding(new Insets(24));

        // Machine info card
        VBox machineCard = createCard("Machine Information", FontAwesomeSolid.DESKTOP);

        GridPane machineGrid = new GridPane();
        machineGrid.setHgap(24);
        machineGrid.setVgap(12);
        machineGrid.setPadding(new Insets(16));

        int row = 0;
        addInfoRow(machineGrid, row++, "Machine ID:", LicenseManager.getMachineId());
        addInfoRow(machineGrid, row++, "OS:", System.getProperty("os.name") + " " + System.getProperty("os.version"));
        addInfoRow(machineGrid, row++, "User:", System.getProperty("user.name"));
        addInfoRow(machineGrid, row++, "Java Version:", System.getProperty("java.version"));

        Button copyMachineId = new Button("Copy Machine ID");
        copyMachineId.setOnAction(e -> {
            javafx.scene.input.ClipboardContent clipContent = new javafx.scene.input.ClipboardContent();
            clipContent.putString(LicenseManager.getMachineId());
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(clipContent);
            ToastNotification.success("Machine ID copied");
        });
        machineGrid.add(copyMachineId, 1, row);

        machineCard.getChildren().add(machineGrid);
        content.getChildren().add(machineCard);

        // Key status card
        VBox keyCard = createCard("Signing Key Status", FontAwesomeSolid.KEY);

        GridPane keyGrid = new GridPane();
        keyGrid.setHgap(24);
        keyGrid.setVgap(12);
        keyGrid.setPadding(new Insets(16));

        row = 0;
        addInfoRow(keyGrid, row++, "Can Sign Licenses:", licenseManager.canSign() ? "✓ Yes" : "✗ No");
        addInfoRow(keyGrid, row++, "Can Verify Licenses:", licenseManager.canVerify() ? "✓ Yes" : "✗ No");
        addInfoRow(keyGrid, row++, "Master Key Present:", licenseManager.hasKeys() ? "✓ Yes" : "✗ No");
        addInfoRow(keyGrid, row++, "Public Key Only:", licenseManager.hasPublicKeyOnly() ? "Yes" : "No");

        keyCard.getChildren().add(keyGrid);
        content.getChildren().add(keyCard);

        // Data directory card
        VBox dataCard = createCard("Data Directory", FontAwesomeSolid.FOLDER);

        GridPane dataGrid = new GridPane();
        dataGrid.setHgap(24);
        dataGrid.setVgap(12);
        dataGrid.setPadding(new Insets(16));

        row = 0;
        addInfoRow(dataGrid, row++, "Path:", dataDirectory.toString());

        Button openDir = new Button("Open in File Manager");
        openDir.setOnAction(e -> {
            try {
                java.awt.Desktop.getDesktop().open(dataDirectory.toFile());
            } catch (Exception ex) {
                ToastNotification.error("Could not open directory");
            }
        });
        dataGrid.add(openDir, 1, row);

        dataCard.getChildren().add(dataGrid);
        content.getChildren().add(dataCard);

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setStyle("-fx-background-color: transparent;");
        tab.setContent(scrollPane);

        return tab;
    }

    private void loadAuditLog(LocalDateTime date) {
        try {
            AuditLogger logger = AuditLogger.getInstance(dataDirectory);
            List<AuditLogger.AuditEntry> entries = logger.readEntries(date);
            auditEntries.clear();
            auditEntries.addAll(entries);

            if (entries.isEmpty()) {
                ToastNotification.info("No audit entries for " + date.toLocalDate());
            }
        } catch (Exception e) {
            log.error("Failed to load audit log", e);
            ToastNotification.error("Failed to load audit log: " + e.getMessage());
        }
    }

    private void exportAuditLog() {
        if (auditEntries.isEmpty()) {
            ToastNotification.warning("No entries to export");
            return;
        }

        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Audit Log");
        fileChooser.setInitialFileName("audit-export-" + LocalDateTime.now().format(
                DateTimeFormatter.ofPattern("yyyy-MM-dd")) + ".csv");
        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        File file = fileChooser.showSaveDialog(owner);
        if (file != null) {
            try {
                StringBuilder sb = new StringBuilder();
                sb.append("Timestamp,User,Action,Details\n");
                for (AuditLogger.AuditEntry entry : auditEntries) {
                    sb.append("\"").append(entry.getTimestampFormatted()).append("\",");
                    sb.append("\"").append(entry.getUsername()).append("\",");
                    sb.append("\"").append(entry.getActionDisplay()).append("\",");
                    sb.append("\"").append(entry.getDetails().replace("\"", "\"\"")).append("\"\n");
                }
                Files.writeString(file.toPath(), sb.toString());
                ToastNotification.success("Audit log exported");
            } catch (Exception e) {
                ToastNotification.error("Export failed: " + e.getMessage());
            }
        }
    }

    private void viewLicenseFile(Path file) {
        try {
            UserLicense license = licenseManager.loadLicense(file);

            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle("License Details");
            alert.setHeaderText(file.getFileName().toString());

            GridPane grid = new GridPane();
            grid.setHgap(16);
            grid.setVgap(8);
            grid.setPadding(new Insets(16));

            int row = 0;
            addInfoRow(grid, row++, "Username:", license.getUsername());
            addInfoRow(grid, row++, "Email:", license.getEmail());
            addInfoRow(grid, row++, "Role:", license.getRole().getDisplayName());
            addInfoRow(grid, row++, "Expires:", license.getExpirationInfo());
            addInfoRow(grid, row++, "Signature:", license.isSignatureValid() ? "✓ Valid" : "✗ Invalid");
            if (license.getMachineId() != null) {
                addInfoRow(grid, row++, "Machine ID:", license.getMachineId());
            }

            alert.getDialogPane().setContent(grid);
            alert.initOwner(owner);
            alert.showAndWait();

        } catch (Exception e) {
            ToastNotification.error("Failed to read license: " + e.getMessage());
        }
    }

    private VBox createCard(String title, FontAwesomeSolid icon) {
        VBox card = new VBox(12);
        card.setPadding(new Insets(20));
        card.setStyle("-fx-background-color: " + AppTheme.surface() + "; -fx-background-radius: 8; " +
                "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.08), 8, 0, 0, 2);");

        HBox header = new HBox(12);
        header.setAlignment(Pos.CENTER_LEFT);

        FontIcon cardIcon = new FontIcon(icon);
        cardIcon.setIconSize(20);
        cardIcon.setIconColor(Color.web(COLOR_PRIMARY));

        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        header.getChildren().addAll(cardIcon, titleLabel);
        card.getChildren().add(header);

        return card;
    }

    private FontIcon createTabIcon(FontAwesomeSolid icon) {
        FontIcon tabIcon = new FontIcon(icon);
        tabIcon.setIconSize(14);
        return tabIcon;
    }

    private void addInfoRow(GridPane grid, int row, String label, String value) {
        Label labelNode = new Label(label);
        labelNode.setStyle("-fx-text-fill: " + COLOR_MUTED + "; -fx-font-size: 12px;");

        Label valueNode = new Label(value != null ? value : "—");
        valueNode.setStyle("-fx-font-size: 12px;");

        grid.add(labelNode, 0, row);
        grid.add(valueNode, 1, row);
    }

    /**
     * Show the user management panel.
     */
    public static void show(Window owner, Path dataDirectory) {
        UserManagementPanel panel = new UserManagementPanel(owner, dataDirectory);
        panel.showAndWait();
    }
}
