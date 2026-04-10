# Reusable UI Components

This document describes the 20+ reusable JavaFX UI utility components in [src/main/java/com/agency/mtacontrol/ui/](../src/main/java/com/agency/mtacontrol/ui/). These are designed to be dropped into any dialog or pane.

> **Note:** All components integrate with [AppTheme](../src/main/java/com/agency/mtacontrol/ui/theme/AppTheme.java) design tokens and respond to dark-mode theme changes via `ThemeManager`.

---

## Data display

### [TableViewEnhancer](../src/main/java/com/agency/mtacontrol/ui/TableViewEnhancer.java)
Adds column visibility toggle, CSV export, row context menu, and live row count to any `TableView`.
```java
TableViewEnhancer<MyRow> enh = new TableViewEnhancer<>(myTable);
HBox toolbar = enh.buildCompactToolbar();   // or .buildToolbar() for full version
container.getChildren().addAll(toolbar, myTable);
```

### [CodeViewer](../src/main/java/com/agency/mtacontrol/ui/components/CodeViewer.java)
Line numbers, monospace font, find, copy, download, word-wrap toggle. Use for config files, logs, or any code.
```java
CodeViewer view = CodeViewer.of(pmtaConfig)
        .readOnly()
        .withLineNumbers()
        .language("pmta")
        .rows(20)
        .build();
```

### [DiffViewer](../src/main/java/com/agency/mtacontrol/ui/components/DiffViewer.java)
Side-by-side or unified diff viewer with color-coded add/remove highlights.
```java
DiffViewer diff = new DiffViewer();
diff.setLeftLabel("Server config");
diff.setRightLabel("Local config");
diff.setContent(serverText, localText);
```

### [SparklineChart](../src/main/java/com/agency/mtacontrol/ui/components/SparklineChart.java)
Canvas-based mini trend chart with 30-point ring buffer. Auto trend color mode or fixed color.
```java
SparklineChart spark = new SparklineChart(160, 28);
spark.setLineColor(AppTheme.SUCCESS);
spark.setData(List.of(96.5, 97.1, 98.0));
spark.addPoint(98.5);   // append live sample
```

### [HealthHeatmap](../src/main/java/com/agency/mtacontrol/ui/components/HealthHeatmap.java)
Generic `HealthHeatmap<T>` grid. Each cell is colored by a `Status` enum (HEALTHY/WARNING/CRITICAL/UNKNOWN/IDLE) with tooltip + click handler.
```java
HealthHeatmap<Server> heat = new HealthHeatmap<>();
heat.setItems(servers, Server::getDisplayName, s -> mapHealthStatus(s));
heat.setOnCellClick(server -> showDetails(server));
```

### [TimelineView](../src/main/java/com/agency/mtacontrol/ui/components/TimelineView.java)
Vertical activity timeline with colored dots + connecting lines + relative timestamps.
```java
TimelineView tl = new TimelineView();
tl.addEntry(new TimelineView.Entry("Deploy", "v2.4.1 shipped", LocalDateTime.now(),
        TimelineView.Type.SUCCESS));
```

### [ServerStatsWidget](../src/main/java/com/agency/mtacontrol/ui/components/ServerStatsWidget.java)
Real-time CPU/Memory/Disk monitoring with threshold colors (green < 75%, orange < 90%, red ≥ 90%) and per-metric sparklines.
```java
ServerStatsWidget stats = new ServerStatsWidget();
stats.setStatsSupplier(() -> fetchStatsOverSsh(server));
stats.start();   // polls every 5s; call stop() on dialog close
```

### [BatchProgressGrid](../src/main/java/com/agency/mtacontrol/ui/components/BatchProgressGrid.java)
Per-target progress rows with status icon, label, progress bar, and message. Optional retry button per row. Thread-safe `update(target, status, progress, message)`.

### [MetricCard](../src/main/java/com/agency/mtacontrol/ui/components/MetricCard.java) & [MetricChip](../src/main/java/com/agency/mtacontrol/ui/components/MetricChip.java)
Stat cards (larger, dashboard-scale) and compact inline chips. Both support status-colored values, trends, click actions, and tooltips.

---

## Input & editing

### [InlineEditableLabel](../src/main/java/com/agency/mtacontrol/ui/components/InlineEditableLabel.java)
Click-to-edit text label. Enter commits, Escape cancels, shake animation on validation error.
```java
InlineEditableLabel name = new InlineEditableLabel(server.getDisplayName());
name.setValidator(s -> s.isBlank() ? "Cannot be empty" : null);
name.setOnCommit(newVal -> { server.setLabel(newVal); vault.saveCurrentVaultAsync(); });
```

### [DateRangePicker](../src/main/java/com/agency/mtacontrol/ui/components/DateRangePicker.java)
Two DatePickers with a quick-preset menu (Today / Yesterday / Last 7 / Last 30 / This month / Last month / Year to date).
```java
DateRangePicker range = new DateRangePicker();
range.setRange(LocalDate.now().minusDays(7), LocalDate.now());
range.setOnRangeChanged((from, to) -> reload(from, to));
```

### [MultiSelectChipPicker](../src/main/java/com/agency/mtacontrol/ui/components/MultiSelectChipPicker.java)
Tag-style multi-select. Selected items shown as removable chips, search-with-autocomplete dropdown for adding.
```java
MultiSelectChipPicker<Server> picker = new MultiSelectChipPicker<>();
picker.setAvailable(allServers);
picker.setLabelFunction(Server::getDisplayName);
picker.setOnChange(sel -> updatePreview(sel));
```

### [CascadingComboBox](../src/main/java/com/agency/mtacontrol/ui/CascadingComboBox.java)
Link parent ComboBox to child so the child's items update when the parent changes.
```java
CascadingComboBox.link(regionCombo, azCombo, region -> azsForRegion(region));
// Or fluent multi-level:
CascadingComboBox.cascade(accounts)
        .then(regionCombo, account -> regionsFor(account))
        .then(azCombo, region -> azsFor(region))
        .build();
```

### [DragReorderSupport](../src/main/java/com/agency/mtacontrol/ui/DragReorderSupport.java)
Enable drag-to-reorder on any `TableView` or `ListView`. Preserves existing cell factories.
```java
DragReorderSupport.enableForTable(myTable, (from, to) -> persistNewOrder());
```

---

## Dialogs & overlays

### [ProgressDialog](../src/main/java/com/agency/mtacontrol/ui/components/ProgressDialog.java)
Modal progress with spinning icon, live status, determinate/indeterminate bar, elapsed + ETA, cancel button. Thread-safe.
```java
ProgressDialog p = new ProgressDialog(owner, "Renewing IPs", "Releasing old addresses...");
p.start();
// from background thread:
p.setStatus("Allocating new addresses...");
p.setProgress(0.5);
if (p.isCancelled()) return;
p.setProgress(1.0);  // auto-closes
```

### [NotificationDrawer](../src/main/java/com/agency/mtacontrol/ui/components/NotificationDrawer.java)
Slide-out drawer from the right with scrim. Type filters, relative time display, mark-all-read, clear-all.

### [WelcomeTourDialog](../src/main/java/com/agency/mtacontrol/ui/components/WelcomeTourDialog.java)
First-run feature tour. Configurable slides with Prev/Next/Skip. `buildDefaultTour(owner)` provides a 5-slide sample.

### [ConnectionStatusBadge](../src/main/java/com/agency/mtacontrol/ui/components/ConnectionStatusBadge.java)
Compact pill badge with colored dot + label. 5 states (CONNECTED with subtle pulse animation / DISCONNECTED / CONNECTING / UNKNOWN / IDLE).

---

## Menus & navigation

### [ContextMenuBuilder](../src/main/java/com/agency/mtacontrol/ui/ContextMenuBuilder.java)
Fluent API for themed context menus.
```java
ContextMenu menu = ContextMenuBuilder.create()
        .item("Copy IP", FontAwesomeSolid.COPY, () -> copyIp(server))
        .item("View Details", FontAwesomeSolid.INFO_CIRCLE, () -> showDetails(server))
        .separator()
        .itemIf(canEdit, "Edit", FontAwesomeSolid.EDIT, () -> edit(server))
        .danger("Delete", FontAwesomeSolid.TRASH, () -> delete(server))
        .build();
```

### [PageTransitions](../src/main/java/com/agency/mtacontrol/ui/PageTransitions.java)
Pre-made animations keyed to [AppTheme.ANIM_*](../src/main/java/com/agency/mtacontrol/ui/theme/AppTheme.java) timing:
- `fadeIn/fadeOut` – simple opacity
- `slideUp/Down/Left/Right` – entrance slides
- `scaleIn/scaleOut` – pop transitions
- `crossFade(oldNode, newNode)` – swap views
- `staggerFadeIn(delayMs, nodes...)` / `staggerSlideUp(...)` – sequenced entrance
- `pulse`, `shake` – attention animations

All return `Animation` instances — call `.play()`.

---

## Infrastructure

### [FontLoader](../src/main/java/com/agency/mtacontrol/ui/FontLoader.java)
Loads bundled TTF files from `/fonts/` classpath at startup. Call `FontLoader.loadAll()` in your `Application.start` before building the UI. Silently falls back to system fonts if TTFs are missing.

### [KeyboardShortcutManager](../src/main/java/com/agency/mtacontrol/ui/KeyboardShortcutManager.java)
Global keyboard shortcut registration for refresh, search, navigation, etc.

---

## Creating a new component

Follow these patterns to keep new components consistent:

1. **Place it** in [src/main/java/com/agency/mtacontrol/ui/components/](../src/main/java/com/agency/mtacontrol/ui/components/) or [src/main/java/com/agency/mtacontrol/ui/](../src/main/java/com/agency/mtacontrol/ui/) if it's a non-Node utility.
2. **Use `AppTheme` tokens** for all colors, spacing, radius, font sizes, and icon sizes — never hard-code.
3. **Use CSS classes** via `getStyleClass().add(...)` for anything non-dynamic. Reserve `setStyle()` for runtime-computed values.
4. **Support dark mode** — CSS classes automatically get dark-mode variants from [dark-theme.css](../src/main/resources/css/dark-theme.css).
5. **Make it thread-safe** — wrap all FX-thread operations in `Platform.runLater` if your component does background work.
6. **Provide a fluent builder** for anything with more than 3 configuration options.
7. **Clean up timers** via `setOnHidden` (for Stages) or scene listeners (for Nodes) to avoid leaks.
