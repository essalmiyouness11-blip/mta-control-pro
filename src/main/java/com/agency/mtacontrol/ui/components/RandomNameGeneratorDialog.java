package com.agency.mtacontrol.ui.components;

import com.agency.mtacontrol.model.UsedNameRegistry;
import com.agency.mtacontrol.model.Vault;
import com.agency.mtacontrol.security.VaultService;
import com.agency.mtacontrol.util.RandomNameGenerator;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;

/**
 * Standalone tool dialog for generating, managing, and configuring random DNS-compatible names.
 * Provides three tabs: Generator, Custom Word List, and Used Names Registry.
 */
public class RandomNameGeneratorDialog extends BaseDialog<Void> {

    private static final DateTimeFormatter DATE_FMT =
            DateTimeFormatter.ofPattern("HH:mm dd/MM/yy").withZone(ZoneId.systemDefault());

    private final VaultService vaultService;
    private final RandomNameGenerator generator = RandomNameGenerator.getInstance();

    // --- Generator tab ---
    private ComboBox<String> styleCombo;
    private Spinner<Integer> countSpinner;
    private TextField contextField;
    private TableView<GeneratedName> generatedTable;
    private ObservableList<GeneratedName> generatedNames = FXCollections.observableArrayList();
    private Label statsLabel;

    // --- Custom Word List tab ---
    private Label statusLabel;
    private Label wordCountLabel;
    private Slider blendSlider;
    private Label blendLabel;
    private ListView<String> previewList;

    // --- Used Names Registry tab ---
    private TableView<UsedNameRegistry.NameEntry> usedTable;
    private ObservableList<UsedNameRegistry.NameEntry> usedEntries = FXCollections.observableArrayList();
    private FilteredList<UsedNameRegistry.NameEntry> filteredUsedEntries;
    private TextField searchField;
    private ComboBox<String> contextFilterCombo;
    private Label registryStatsLabel;

    public RandomNameGeneratorDialog(VaultService vaultService) {
        super("Random Name Generator", FontAwesomeSolid.DICE, DialogType.INFO);
        this.vaultService = vaultService;

        setHeaderDescription("Generate, manage, and configure random DNS-compatible names");

        buildContent();

        // Footer close button
        Button closeBtn = new Button("Close");
        styleSecondaryButton(closeBtn);
        closeBtn.setOnAction(e -> close());
        footerContainer.getChildren().add(closeBtn);

        // Dialog sizing
        getDialogPane().setPrefWidth(750);
        getDialogPane().setPrefHeight(650);
    }

    private void buildContent() {
        TabPane tabPane = new TabPane();
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabPane.setStyle("-fx-background-color: transparent;");

        Tab generatorTab = new Tab("Generator");
        generatorTab.setGraphic(createTabIcon(FontAwesomeSolid.RANDOM));
        generatorTab.setContent(buildGeneratorTab());

        Tab wordListTab = new Tab("Custom Word List");
        wordListTab.setGraphic(createTabIcon(FontAwesomeSolid.FILE_ALT));
        wordListTab.setContent(buildWordListTab());

        Tab registryTab = new Tab("Used Names Registry");
        registryTab.setGraphic(createTabIcon(FontAwesomeSolid.DATABASE));
        registryTab.setContent(buildRegistryTab());

        tabPane.getTabs().addAll(generatorTab, wordListTab, registryTab);

        // Refresh registry data when switching to the registry tab
        tabPane.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> {
            if (newTab == registryTab) {
                refreshRegistryData();
            }
        });

        VBox.setVgrow(tabPane, Priority.ALWAYS);
        contentContainer.getChildren().add(tabPane);
    }

    // ==================== Tab 1: Generator ====================

    private VBox buildGeneratorTab() {
        VBox root = new VBox(12);
        root.setPadding(new Insets(12));

        // Controls row
        HBox controlsRow = new HBox(10);
        controlsRow.setAlignment(Pos.CENTER_LEFT);

        // Style selector
        Label styleLabel = createSmallFieldLabel("Style:");
        styleCombo = new ComboBox<>();
        styleCombo.getItems().add("Random Mix");
        for (RandomNameGenerator.Style s : RandomNameGenerator.Style.values()) {
            styleCombo.getItems().add(formatStyleName(s));
        }
        styleCombo.setValue("Random Mix");
        styleCombo.setPrefWidth(160);
        styleCombo.setStyle(comboStyle());

        // Count spinner
        Label countLabel = createSmallFieldLabel("Count:");
        countSpinner = new Spinner<>(1, 100, 10);
        countSpinner.setEditable(true);
        countSpinner.setPrefWidth(80);
        countSpinner.setStyle(inputStyle());

        // Context field
        Label ctxLabel = createSmallFieldLabel("Context:");
        contextField = new TextField();
        contextField.setPromptText("SPF, PTR, RDNS...");
        contextField.setPrefWidth(130);
        contextField.setStyle(inputStyle());

        // Generate button
        Button generateBtn = new Button("Generate");
        FontIcon genIcon = new FontIcon(FontAwesomeSolid.BOLT);
        genIcon.setIconColor(Color.WHITE);
        genIcon.setIconSize(13);
        generateBtn.setGraphic(genIcon);
        generateBtn.setStyle(AppTheme.buttonStyle(AppTheme.SUCCESS, "#FFFFFF"));
        generateBtn.setOnAction(e -> onGenerate());

        controlsRow.getChildren().addAll(
                styleLabel, styleCombo,
                countLabel, countSpinner,
                ctxLabel, contextField,
                generateBtn
        );

        // Generated names table
        generatedTable = new TableView<>(generatedNames);
        generatedTable.setPlaceholder(new Label("Click Generate to create names"));
        generatedTable.setStyle(tableStyle());

        TableColumn<GeneratedName, String> numCol = new TableColumn<>("#");
        numCol.setCellValueFactory(cd ->
                new SimpleStringProperty(String.valueOf(generatedNames.indexOf(cd.getValue()) + 1)));
        numCol.setPrefWidth(40);
        numCol.setSortable(false);

        TableColumn<GeneratedName, String> nameCol = new TableColumn<>("Name");
        nameCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().name));
        nameCol.setPrefWidth(380);

        TableColumn<GeneratedName, String> styleCol = new TableColumn<>("Style");
        styleCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().style));
        styleCol.setPrefWidth(160);

        generatedTable.getColumns().addAll(numCol, nameCol, styleCol);
        generatedTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        VBox.setVgrow(generatedTable, Priority.ALWAYS);

        // Action buttons row
        HBox actionsRow = new HBox(8);
        actionsRow.setAlignment(Pos.CENTER_LEFT);

        Button copyAllBtn = createActionButton("Copy All", FontAwesomeSolid.COPY, AppTheme.PRIMARY);
        copyAllBtn.setOnAction(e -> onCopyAll());

        Button copySelectedBtn = createActionButton("Copy Selected", FontAwesomeSolid.CHECK_SQUARE, AppTheme.INFO);
        copySelectedBtn.setOnAction(e -> onCopySelected());

        Button clearBtn = createActionButton("Clear", FontAwesomeSolid.TRASH, AppTheme.NEUTRAL);
        clearBtn.setOnAction(e -> {
            generatedNames.clear();
            updateGeneratorStats();
        });

        // Stats label (right-aligned)
        statsLabel = new Label();
        statsLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        HBox.setHgrow(statsLabel, Priority.ALWAYS);
        statsLabel.setMaxWidth(Double.MAX_VALUE);
        statsLabel.setAlignment(Pos.CENTER_RIGHT);

        actionsRow.getChildren().addAll(copyAllBtn, copySelectedBtn, clearBtn, statsLabel);

        updateGeneratorStats();

        root.getChildren().addAll(controlsRow, generatedTable, actionsRow);
        return root;
    }

    private void onGenerate() {
        int count = countSpinner.getValue();
        String context = contextField.getText() != null ? contextField.getText().trim() : "";
        String selectedStyle = styleCombo.getValue();

        UsedNameRegistry registry = getRegistry();

        List<GeneratedName> batch = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String name;
            String usedStyle;

            if ("Random Mix".equals(selectedStyle)) {
                RandomNameGenerator.Style[] styles = RandomNameGenerator.Style.values();
                RandomNameGenerator.Style randomStyle = styles[new Random().nextInt(styles.length)];
                name = generator.generate(randomStyle);
                usedStyle = formatStyleName(randomStyle);
            } else {
                RandomNameGenerator.Style style = parseStyleName(selectedStyle);
                name = generator.generate(style);
                usedStyle = selectedStyle;
            }

            // Register in persistent registry
            if (registry != null) {
                registry.register(name, context.isEmpty() ? "auto" : context);
            }

            batch.add(new GeneratedName(name, usedStyle));
        }

        generatedNames.addAll(batch);

        // Persist
        saveVaultQuietly();

        updateGeneratorStats();
        ToastNotification.success("Generated " + count + " name(s)");
    }

    private void onCopyAll() {
        if (generatedNames.isEmpty()) {
            ToastNotification.info("No names to copy");
            return;
        }
        String text = generatedNames.stream()
                .map(n -> n.name)
                .collect(Collectors.joining("\n"));
        copyToClipboard(text);
        ToastNotification.success("Copied " + generatedNames.size() + " name(s) to clipboard");
    }

    private void onCopySelected() {
        List<GeneratedName> selected = generatedTable.getSelectionModel().getSelectedItems();
        if (selected.isEmpty()) {
            ToastNotification.info("No names selected");
            return;
        }
        String text = selected.stream()
                .map(n -> n.name)
                .collect(Collectors.joining("\n"));
        copyToClipboard(text);
        ToastNotification.success("Copied " + selected.size() + " name(s) to clipboard");
    }

    private void updateGeneratorStats() {
        UsedNameRegistry registry = getRegistry();
        int usedTotal = registry != null ? registry.size() : 0;
        statsLabel.setText("Generated: " + generatedNames.size() +
                " | Used total: " + usedTotal + " / " + UsedNameRegistry.MAX_ENTRIES);
    }

    // ==================== Tab 2: Custom Word List ====================

    private VBox buildWordListTab() {
        VBox root = new VBox(12);
        root.setPadding(new Insets(12));

        // Status card
        VBox statusCard = new VBox(6);
        statusCard.setPadding(new Insets(12));
        statusCard.setStyle("-fx-background-color: " + AppTheme.bgSecondary() + "; " +
                "-fx-background-radius: 8; -fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 8;");

        Label statusTitle = new Label("Current Status");
        statusTitle.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        statusLabel = new Label();
        statusLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        wordCountLabel = new Label();
        wordCountLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");

        statusCard.getChildren().addAll(statusTitle, statusLabel, wordCountLabel);
        refreshWordListStatus();

        // Upload and Clear buttons
        HBox buttonRow = new HBox(8);
        buttonRow.setAlignment(Pos.CENTER_LEFT);

        Button uploadBtn = createActionButton("Upload Word List", FontAwesomeSolid.UPLOAD, AppTheme.PRIMARY);
        uploadBtn.setOnAction(e -> onUploadWordList());

        Button clearListBtn = createActionButton("Clear Word List", FontAwesomeSolid.TIMES, AppTheme.DANGER);
        clearListBtn.setOnAction(e -> onClearWordList());

        buttonRow.getChildren().addAll(uploadBtn, clearListBtn);

        // Blend slider
        VBox blendBox = new VBox(6);
        Label blendTitle = new Label("Custom / Faker Blend Ratio");
        blendTitle.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        blendSlider = new Slider(0, 100, generator.getCustomBlendPercent());
        blendSlider.setShowTickLabels(true);
        blendSlider.setShowTickMarks(true);
        blendSlider.setMajorTickUnit(25);
        blendSlider.setMinorTickCount(4);
        blendSlider.setBlockIncrement(5);

        blendLabel = new Label();
        blendLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        updateBlendLabel((int) blendSlider.getValue());

        blendSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            int val = newVal.intValue();
            generator.setCustomBlendPercent(val);
            updateBlendLabel(val);
        });

        blendBox.getChildren().addAll(blendTitle, blendSlider, blendLabel);

        // Preview section
        Label previewTitle = new Label("Word Preview (first 100 words)");
        previewTitle.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + ";");

        previewList = new ListView<>();
        previewList.setPlaceholder(new Label("No custom word list loaded"));
        previewList.setStyle("-fx-background-color: " + AppTheme.surface() + "; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 6;");
        VBox.setVgrow(previewList, Priority.ALWAYS);

        refreshPreviewList();

        root.getChildren().addAll(statusCard, buttonRow, blendBox, previewTitle, previewList);
        return root;
    }

    private void onUploadWordList() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Select Word List File");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Text Files", "*.txt"));

        File file = fc.showOpenDialog(getDialogPane().getScene().getWindow());
        if (file == null) return;

        try {
            Path path = file.toPath();
            generator.loadCustomWordList(path);

            // Save path to preferences
            Preferences prefs = Preferences.userNodeForPackage(RandomNameGeneratorDialog.class);
            prefs.put("randomNames.customWordListPath", path.toAbsolutePath().toString());

            refreshWordListStatus();
            refreshPreviewList();
            ToastNotification.success("Word list loaded: " + file.getName());
        } catch (Exception ex) {
            ToastNotification.error("Failed to load word list: " + ex.getMessage());
        }
    }

    private void onClearWordList() {
        generator.clearCustomWordList();

        Preferences prefs = Preferences.userNodeForPackage(RandomNameGeneratorDialog.class);
        prefs.remove("randomNames.customWordListPath");

        refreshWordListStatus();
        previewList.getItems().clear();
        ToastNotification.info("Custom word list cleared");
    }

    private void refreshWordListStatus() {
        if (generator.hasCustomWordList()) {
            Path path = generator.getCustomWordListPath();
            String filename = path != null ? path.getFileName().toString() : "unknown";
            statusLabel.setText("File: " + filename);
            wordCountLabel.setText("Words: " + generator.getCustomWordCount());
        } else {
            statusLabel.setText("Using built-in DataFaker");
            wordCountLabel.setText("");
        }
    }

    private void refreshPreviewList() {
        previewList.getItems().clear();
        Path path = generator.getCustomWordListPath();
        if (path == null || !Files.exists(path)) return;

        try {
            List<String> words = Files.readAllLines(path).stream()
                    .map(String::trim)
                    .filter(w -> !w.isEmpty() && !w.startsWith("#"))
                    .limit(100)
                    .collect(Collectors.toList());
            previewList.getItems().addAll(words);
        } catch (Exception ex) {
            previewList.getItems().add("Error reading file: " + ex.getMessage());
        }
    }

    private void updateBlendLabel(int value) {
        blendLabel.setText(value + "% Custom / " + (100 - value) + "% Faker");
    }

    // ==================== Tab 3: Used Names Registry ====================

    private VBox buildRegistryTab() {
        VBox root = new VBox(10);
        root.setPadding(new Insets(12));

        // Search and filter row
        HBox filterRow = new HBox(10);
        filterRow.setAlignment(Pos.CENTER_LEFT);

        searchField = new TextField();
        searchField.setPromptText("Search names...");
        searchField.setPrefWidth(250);
        searchField.setStyle(inputStyle());

        FontIcon searchIcon = new FontIcon(FontAwesomeSolid.SEARCH);
        searchIcon.setIconSize(12);
        searchIcon.setIconColor(Color.web(AppTheme.textSecondary()));

        Label filterLabel = createSmallFieldLabel("Context:");
        contextFilterCombo = new ComboBox<>();
        contextFilterCombo.setPrefWidth(120);
        contextFilterCombo.setStyle(comboStyle());

        filterRow.getChildren().addAll(searchIcon, searchField, filterLabel, contextFilterCombo);

        // Used names table
        usedEntries.setAll(getRegistryEntries());
        filteredUsedEntries = new FilteredList<>(usedEntries, p -> true);

        usedTable = new TableView<>(filteredUsedEntries);
        usedTable.setPlaceholder(new Label("No used names found"));
        usedTable.setStyle(tableStyle());
        usedTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        TableColumn<UsedNameRegistry.NameEntry, String> nameCol = new TableColumn<>("Name");
        nameCol.setCellValueFactory(cd ->
                new SimpleStringProperty(cd.getValue().name != null ? cd.getValue().name : ""));
        nameCol.setPrefWidth(280);

        TableColumn<UsedNameRegistry.NameEntry, String> ctxCol = new TableColumn<>("Context");
        ctxCol.setCellValueFactory(cd ->
                new SimpleStringProperty(cd.getValue().context != null ? cd.getValue().context : ""));
        ctxCol.setPrefWidth(150);

        TableColumn<UsedNameRegistry.NameEntry, String> dateCol = new TableColumn<>("Created At");
        dateCol.setCellValueFactory(cd -> {
            Instant ts = cd.getValue().createdAt;
            return new SimpleStringProperty(ts != null ? DATE_FMT.format(ts) : "");
        });
        dateCol.setPrefWidth(130);

        usedTable.getColumns().addAll(nameCol, ctxCol, dateCol);
        VBox.setVgrow(usedTable, Priority.ALWAYS);

        // Wire up search and filter
        searchField.textProperty().addListener((obs, oldVal, newVal) -> applyRegistryFilter());
        contextFilterCombo.valueProperty().addListener((obs, oldVal, newVal) -> applyRegistryFilter());

        // Action buttons
        HBox actionsRow = new HBox(8);
        actionsRow.setAlignment(Pos.CENTER_LEFT);

        Button deleteBtn = createActionButton("Delete Selected", FontAwesomeSolid.TRASH_ALT, AppTheme.DANGER);
        deleteBtn.setOnAction(e -> onDeleteSelected());

        Button exportBtn = createActionButton("Export CSV", FontAwesomeSolid.FILE_EXPORT, AppTheme.PRIMARY);
        exportBtn.setOnAction(e -> onExportCsv());

        Button clearAllBtn = createActionButton("Clear All", FontAwesomeSolid.TIMES_CIRCLE, AppTheme.DANGER);
        clearAllBtn.setOnAction(e -> onClearAllRegistry());

        registryStatsLabel = new Label();
        registryStatsLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        HBox.setHgrow(registryStatsLabel, Priority.ALWAYS);
        registryStatsLabel.setMaxWidth(Double.MAX_VALUE);
        registryStatsLabel.setAlignment(Pos.CENTER_RIGHT);

        actionsRow.getChildren().addAll(deleteBtn, exportBtn, clearAllBtn, registryStatsLabel);

        // Populate filters and stats
        refreshContextFilter();
        updateRegistryStats();

        root.getChildren().addAll(filterRow, usedTable, actionsRow);
        return root;
    }

    private void refreshRegistryData() {
        usedEntries.setAll(getRegistryEntries());
        refreshContextFilter();
        updateRegistryStats();
        applyRegistryFilter();
    }

    private void refreshContextFilter() {
        String currentSelection = contextFilterCombo.getValue();
        contextFilterCombo.getItems().clear();
        contextFilterCombo.getItems().add("All");

        UsedNameRegistry registry = getRegistry();
        if (registry != null) {
            Map<String, Long> stats = registry.getStatsByContext();
            contextFilterCombo.getItems().addAll(stats.keySet());
        }

        if (currentSelection != null && contextFilterCombo.getItems().contains(currentSelection)) {
            contextFilterCombo.setValue(currentSelection);
        } else {
            contextFilterCombo.setValue("All");
        }
    }

    private void applyRegistryFilter() {
        String searchText = searchField.getText() != null ? searchField.getText().trim().toLowerCase() : "";
        String contextFilter = contextFilterCombo.getValue();

        filteredUsedEntries.setPredicate(entry -> {
            boolean matchesSearch = searchText.isEmpty() ||
                    (entry.name != null && entry.name.contains(searchText)) ||
                    (entry.context != null && entry.context.toLowerCase().contains(searchText));

            boolean matchesContext = "All".equals(contextFilter) || contextFilter == null ||
                    (entry.context != null && entry.context.startsWith(contextFilter));

            return matchesSearch && matchesContext;
        });
    }

    private void onDeleteSelected() {
        List<UsedNameRegistry.NameEntry> selected = new ArrayList<>(usedTable.getSelectionModel().getSelectedItems());
        if (selected.isEmpty()) {
            ToastNotification.info("No entries selected");
            return;
        }

        UsedNameRegistry registry = getRegistry();
        if (registry == null) return;

        int removed = 0;
        for (UsedNameRegistry.NameEntry entry : selected) {
            if (registry.removeEntry(entry.name)) {
                removed++;
            }
        }

        saveVaultQuietly();
        refreshRegistryData();
        updateGeneratorStats();
        ToastNotification.success("Deleted " + removed + " entry(ies)");
    }

    private void onExportCsv() {
        UsedNameRegistry registry = getRegistry();
        if (registry == null || registry.size() == 0) {
            ToastNotification.info("No entries to export");
            return;
        }

        FileChooser fc = new FileChooser();
        fc.setTitle("Export Used Names as CSV");
        fc.setInitialFileName("used-names-export.csv");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        File file = fc.showSaveDialog(getDialogPane().getScene().getWindow());
        if (file == null) return;

        try {
            List<String> lines = registry.exportAsCsv();
            Files.write(file.toPath(), lines);
            ToastNotification.success("Exported " + (lines.size() - 1) + " entries to " + file.getName());
        } catch (Exception ex) {
            ToastNotification.error("Export failed: " + ex.getMessage());
        }
    }

    private void onClearAllRegistry() {
        UsedNameRegistry registry = getRegistry();
        if (registry == null || registry.size() == 0) {
            ToastNotification.info("Registry is already empty");
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Clear All Used Names");
        confirm.setHeaderText("Are you sure?");
        confirm.setContentText("This will permanently delete all " + registry.size() +
                " entries from the used names registry. This cannot be undone.");
        confirm.initModality(Modality.APPLICATION_MODAL);

        Optional<ButtonType> result = confirm.showAndWait();
        if (result.isPresent() && result.get() == ButtonType.OK) {
            registry.getEntries().clear();
            saveVaultQuietly();
            refreshRegistryData();
            updateGeneratorStats();
            ToastNotification.success("Registry cleared");
        }
    }

    private void updateRegistryStats() {
        UsedNameRegistry registry = getRegistry();
        if (registry == null) {
            registryStatsLabel.setText("Total: 0 / " + UsedNameRegistry.MAX_ENTRIES);
            return;
        }

        Map<String, Long> stats = registry.getStatsByContext();
        long total = registry.size();
        long spf = stats.getOrDefault("SPF", 0L);
        long ptr = stats.getOrDefault("PTR", 0L);
        long rdns = stats.getOrDefault("RDNS", 0L);
        long other = total - spf - ptr - rdns;

        registryStatsLabel.setText(String.format("Total: %d / %s | SPF: %d | PTR: %d | RDNS: %d | Other: %d",
                total, UsedNameRegistry.MAX_ENTRIES, spf, ptr, rdns, Math.max(0, other)));
    }

    // ==================== Helpers ====================

    private UsedNameRegistry getRegistry() {
        Vault vault = vaultService.getCurrentVault();
        return vault != null ? vault.getUsedNameRegistry() : null;
    }

    private List<UsedNameRegistry.NameEntry> getRegistryEntries() {
        UsedNameRegistry registry = getRegistry();
        return registry != null ? new ArrayList<>(registry.getEntries()) : Collections.emptyList();
    }

    private void saveVaultQuietly() {
        try {
            vaultService.saveCurrentVault();
        } catch (Exception ex) {
            ToastNotification.error("Failed to save vault: " + ex.getMessage());
        }
    }

    private void copyToClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private String formatStyleName(RandomNameGenerator.Style style) {
        String raw = style.name().replace("_", " ");
        StringBuilder sb = new StringBuilder();
        for (String word : raw.split(" ")) {
            if (!sb.isEmpty()) sb.append(" ");
            sb.append(word.charAt(0)).append(word.substring(1).toLowerCase());
        }
        return sb.toString();
    }

    private RandomNameGenerator.Style parseStyleName(String display) {
        String enumName = display.toUpperCase().replace(" ", "_");
        try {
            return RandomNameGenerator.Style.valueOf(enumName);
        } catch (IllegalArgumentException e) {
            return RandomNameGenerator.Style.ADJECTIVE_NOUN;
        }
    }

    private FontIcon createTabIcon(FontAwesomeSolid icon) {
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(14);
        fi.setIconColor(Color.web(AppTheme.textSecondary()));
        return fi;
    }

    private Label createSmallFieldLabel(String text) {
        Label label = new Label(text);
        label.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textSecondary() + ";");
        return label;
    }

    private Button createActionButton(String text, FontAwesomeSolid icon, String color) {
        Button btn = new Button(text);
        FontIcon fi = new FontIcon(icon);
        fi.setIconSize(13);
        fi.setIconColor(Color.web(color));
        btn.setGraphic(fi);
        btn.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + AppTheme.textPrimary() + "; " +
                "-fx-background-color: " + AppTheme.surface() + "; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 6; -fx-background-radius: 6; " +
                "-fx-padding: 6 12; -fx-cursor: hand;");
        return btn;
    }

    private String inputStyle() {
        return "-fx-font-size: 12px; -fx-background-color: " + AppTheme.surface() + "; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 6; -fx-background-radius: 6; " +
                "-fx-text-fill: " + AppTheme.textPrimary() + ";";
    }

    private String comboStyle() {
        return "-fx-font-size: 12px; -fx-background-color: " + AppTheme.surface() + "; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 6; -fx-background-radius: 6;";
    }

    private String tableStyle() {
        return "-fx-background-color: " + AppTheme.surface() + "; " +
                "-fx-border-color: " + AppTheme.border() + "; -fx-border-radius: 6;";
    }

    // ==================== Inner record ====================

    private static class GeneratedName {
        final String name;
        final String style;

        GeneratedName(String name, String style) {
            this.name = name;
            this.style = style;
        }
    }
}
