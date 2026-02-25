# MTA Control Center - Feature Implementation Plan

## Overview
This plan covers implementation of table improvements, dark mode, notifications, audit/history, and quick-win features.

---

## Phase 1: Foundation Services (New Files)

### 1.1 UserPreferencesService
**File:** `src/main/java/com/agency/mtacontrol/service/UserPreferencesService.java`

Stores user preferences in JSON format in the data directory.

```java
public class UserPreferencesService {
    // Preferences to store:
    - tableColumnOrder: Map<String, List<String>>     // table ID -> column order
    - tableColumnVisibility: Map<String, Set<String>> // table ID -> hidden columns
    - tableColumnWidths: Map<String, Map<String, Double>> // table ID -> column widths
    - darkModeEnabled: boolean
    - favoriteInstances: Set<String>                  // instance IDs
    - recentOperations: List<RecentOperation>         // last 20 operations
    - notificationSettings: NotificationSettings
    - filterPresets: Map<String, FilterPreset>        // saved filter configurations
}
```

### 1.2 NotificationService
**File:** `src/main/java/com/agency/mtacontrol/service/NotificationService.java`

Desktop and email notifications.

```java
public class NotificationService {
    // Desktop notifications using java.awt.SystemTray
    void showDesktopNotification(String title, String message, NotificationType type)

    // Email notifications using JavaMail
    void sendEmailAlert(String subject, String body, AlertPriority priority)

    // Settings
    void setDesktopNotificationsEnabled(boolean enabled)
    void setEmailSettings(String smtpHost, int port, String from, String to)
}
```

### 1.3 IPHistoryService
**File:** `src/main/java/com/agency/mtacontrol/service/IPHistoryService.java`

Tracks all changes to IPs over time.

```java
public class IPHistoryService {
    // Store events in daily JSON files
    void recordEvent(String publicIp, IPEventType type, String details)
    List<IPHistoryEvent> getHistory(String publicIp, LocalDate from, LocalDate to)

    enum IPEventType {
        ALLOCATED, RELEASED, ASSOCIATED, DISASSOCIATED,
        PTR_SET, PTR_CLEARED, BLACKLISTED, CLEARED_FROM_BLACKLIST
    }
}
```

---

## Phase 2: Table Improvements

### 2.1 EnhancedTableView Component
**File:** `src/main/java/com/agency/mtacontrol/ui/components/EnhancedTableView.java`

Wrapper around TableView with enhanced features.

**Features:**
- Column visibility toggle (right-click header context menu)
- Column reordering (drag & drop)
- Column width persistence
- Row coloring based on status
- Shift+Click multi-select
- Keyboard shortcuts

```java
public class EnhancedTableView<T> extends TableView<T> {
    // Configuration
    void setTableId(String id)  // for preference persistence
    void setRowColorFunction(Function<T, RowStatus> colorFn)
    void enableColumnCustomization(boolean enable)
    void enableInlineEditing(boolean enable)

    // Batch selection
    void selectAllWithPTR()
    void selectAllBlacklisted()
    void selectByAge(int days)
    void selectByRegion(String region)

    // Persistence
    void saveLayout()
    void loadLayout()

    enum RowStatus { HEALTHY, WARNING, ERROR, NEUTRAL }
}
```

### 2.2 AdvancedFilterPanel
**File:** `src/main/java/com/agency/mtacontrol/ui/components/AdvancedFilterPanel.java`

Multi-criteria filter panel.

```java
public class AdvancedFilterPanel extends VBox {
    // Filter criteria
    - Region dropdown (multi-select)
    - PTR Status (Has PTR / No PTR / Invalid PTR)
    - IP Age slider (0-365 days)
    - Blacklist status (Clean / Blacklisted / Unknown)
    - Associated (Yes / No)
    - Instance state (Running / Stopped)

    // Preset management
    void saveFilterPreset(String name)
    void loadFilterPreset(String name)
    void clearFilters()

    // Events
    void setOnFilterChanged(Consumer<FilterCriteria> handler)
}
```

### 2.3 InlineEditableCell
**File:** `src/main/java/com/agency/mtacontrol/ui/components/InlineEditableCell.java`

Table cell that supports inline editing.

```java
public class InlineEditableCell<S, T> extends TableCell<S, T> {
    // Double-click to edit
    // Enter to save, Escape to cancel
    // Visual feedback during edit
    void setOnEditCommit(Consumer<T> handler)
    void setValidator(Predicate<String> validator)
}
```

### 2.4 Row Coloring in TableViewStyler
**Update:** `src/main/java/com/agency/mtacontrol/ui/TableViewStyler.java`

Add methods for conditional row styling:

```java
// Add row factory that applies colors based on data
static <T> void applyConditionalRowStyle(TableView<T> table,
    Function<T, RowStatus> statusFn) {
    table.setRowFactory(tv -> new TableRow<T>() {
        @Override
        protected void updateItem(T item, boolean empty) {
            super.updateItem(item, empty);
            if (item == null || empty) {
                setStyle("");
            } else {
                switch (statusFn.apply(item)) {
                    case HEALTHY -> setStyle("-fx-background-color: #E6F4EA;");
                    case WARNING -> setStyle("-fx-background-color: #FFF8E1;");
                    case ERROR -> setStyle("-fx-background-color: #FFEBEE;");
                    default -> setStyle("");
                }
            }
        }
    });
}
```

---

## Phase 3: Dark Mode

### 3.1 Dark Theme CSS
**File:** `src/main/resources/css/dark-theme.css`

Complete dark theme stylesheet:

```css
/* Dark mode color variables */
.root.dark-mode {
    -fx-background-color: #0D1117;
    -color-bg-primary: #0D1117;
    -color-surface: #161B22;
    -color-surface-elevated: #21262D;
    -color-border: #30363D;
    -color-text-primary: #C9D1D9;
    -color-text-secondary: #8B949E;
}

/* Override all component styles for dark mode */
.dark-mode .table-view { ... }
.dark-mode .button { ... }
.dark-mode .text-field { ... }
/* etc. */
```

### 3.2 ThemeManager
**File:** `src/main/java/com/agency/mtacontrol/ui/ThemeManager.java`

```java
public class ThemeManager {
    private static ThemeManager instance;
    private boolean darkMode = false;

    void setDarkMode(boolean enabled) {
        this.darkMode = enabled;
        Scene scene = getMainScene();
        if (enabled) {
            scene.getRoot().getStyleClass().add("dark-mode");
            scene.getStylesheets().add("/css/dark-theme.css");
        } else {
            scene.getRoot().getStyleClass().remove("dark-mode");
            scene.getStylesheets().remove("/css/dark-theme.css");
        }
        // Save preference
        UserPreferencesService.getInstance().setDarkMode(enabled);
    }

    boolean isDarkMode() { return darkMode; }
}
```

### 3.3 Theme Toggle in Settings
**Update:** MainController.java `buildSettingsView()`

Add dark mode toggle switch in settings panel.

---

## Phase 4: Keyboard Shortcuts & Context Menus

### 4.1 Global Keyboard Shortcuts
**File:** `src/main/java/com/agency/mtacontrol/ui/KeyboardShortcutManager.java`

```java
public class KeyboardShortcutManager {
    void setupGlobalShortcuts(Scene scene) {
        scene.getAccelerators().put(
            new KeyCodeCombination(KeyCode.R, KeyCombination.CONTROL_DOWN),
            this::refreshCurrentView);

        scene.getAccelerators().put(
            new KeyCodeCombination(KeyCode.DELETE),
            this::releaseSelectedIPs);

        scene.getAccelerators().put(
            new KeyCodeCombination(KeyCode.C, KeyCombination.CONTROL_DOWN),
            this::copySelectedIPs);

        scene.getAccelerators().put(
            new KeyCodeCombination(KeyCode.F, KeyCombination.CONTROL_DOWN),
            this::focusSearchBox);

        scene.getAccelerators().put(
            new KeyCodeCombination(KeyCode.D, KeyCombination.CONTROL_DOWN),
            this::toggleDarkMode);
    }
}
```

### 4.2 Enhanced Context Menu
**Update:** MainController.java - IP table context menu

```java
ContextMenu createIPContextMenu() {
    return new ContextMenuBuilder()
        .addItem("Copy IP", FontAwesomeSolid.COPY, "Ctrl+C", this::copyIP)
        .addItem("Copy All Selected IPs", FontAwesomeSolid.CLIPBOARD, null, this::copyAllIPs)
        .addSeparator()
        .addItem("Set PTR Record", FontAwesomeSolid.EDIT, null, this::setPTR)
        .addItem("View PTR History", FontAwesomeSolid.HISTORY, null, this::viewPTRHistory)
        .addSeparator()
        .addItem("Add to Favorites", FontAwesomeSolid.STAR, null, this::addToFavorites)
        .addSeparator()
        .addItem("Release IP", FontAwesomeSolid.TRASH, "Delete", this::releaseIP)
        .build();
}
```

### 4.3 Shift+Click Multi-Select
**Update:** EnhancedTableView

```java
void setupShiftClickSelection() {
    setOnMouseClicked(event -> {
        if (event.isShiftDown() && lastSelectedIndex >= 0) {
            int currentIndex = getSelectionModel().getSelectedIndex();
            int start = Math.min(lastSelectedIndex, currentIndex);
            int end = Math.max(lastSelectedIndex, currentIndex);
            getSelectionModel().selectRange(start, end + 1);
        }
        lastSelectedIndex = getSelectionModel().getSelectedIndex();
    });
}
```

---

## Phase 5: Audit & History UI

### 5.1 OperationHistoryPanel
**File:** `src/main/java/com/agency/mtacontrol/ui/components/OperationHistoryPanel.java`

Full audit log viewer with filtering.

```java
public class OperationHistoryPanel extends VBox {
    // Filter controls
    - Date range picker
    - Operation type dropdown
    - Status filter (Success/Failed/All)
    - Search text field

    // Table columns
    - Timestamp, User, Type, Name, Status, Duration, Result

    // Actions
    - Export to CSV
    - Export to PDF
    - Clear selection
    - View details (modal)
}
```

### 5.2 IPTimelineView
**File:** `src/main/java/com/agency/mtacontrol/ui/components/IPTimelineView.java`

Visual timeline of IP history.

```java
public class IPTimelineView extends VBox {
    void setIP(String publicIp)

    // Shows vertical timeline with events:
    // - Allocation date
    // - PTR changes
    // - Association/disassociation
    // - Blacklist status changes

    // Each event shows:
    // - Icon (based on type)
    // - Timestamp
    // - Description
    // - User who performed action
}
```

### 5.3 ReportExporter
**File:** `src/main/java/com/agency/mtacontrol/service/ReportExporter.java`

```java
public class ReportExporter {
    // CSV export (existing pattern)
    void exportToCSV(File file, List<AuditEntry> entries)

    // PDF export using iText or Apache PDFBox
    void exportToPDF(File file, List<AuditEntry> entries, ReportOptions options)

    static class ReportOptions {
        String title;
        boolean includeCharts;
        boolean includeStatistics;
        LocalDate fromDate;
        LocalDate toDate;
    }
}
```

---

## Phase 6: Quick Wins Integration

### 6.1 Search Box Enhancement
**Update:** MainController.java

```java
// Instant search with debounce
TextField searchField = new TextField();
searchField.setPromptText("Search IPs, instances, PTR records... (Ctrl+F)");
searchField.textProperty().addListener((obs, old, val) -> {
    // Debounce 200ms
    searchDebouncer.debounce(() -> applyFilter(val));
});
```

### 6.2 Favorites System
**Update:** UserPreferencesService + MainController

```java
// In toolbar
Button favoritesBtn = createToolbarButton("Favorites", FontAwesomeSolid.STAR);
favoritesBtn.setOnAction(e -> showFavoritesPanel());

// In context menu
"Add to Favorites" / "Remove from Favorites"

// Favorites panel shows pinned instances with quick actions
```

### 6.3 Recent Operations Widget
**File:** `src/main/java/com/agency/mtacontrol/ui/components/RecentOperationsWidget.java`

Small widget showing last 5 operations with status.

```java
public class RecentOperationsWidget extends VBox {
    // Compact list showing:
    // - Operation icon
    // - Name (truncated)
    // - Status badge
    // - "X minutes ago"

    // Click to expand Operation Center
}
```

---

## Implementation Order

### Sprint 1: Foundation (Days 1-2)
1. UserPreferencesService
2. NotificationService (desktop only first)
3. ThemeManager + dark-theme.css
4. KeyboardShortcutManager

### Sprint 2: Table Improvements (Days 3-5)
5. EnhancedTableView base
6. Column customization (visibility, reorder)
7. Row coloring
8. Shift+Click selection
9. Enhanced context menus

### Sprint 3: Filtering & Search (Days 6-7)
10. AdvancedFilterPanel
11. Batch selection modes
12. Search box improvements
13. Filter presets

### Sprint 4: Audit & History (Days 8-9)
14. IPHistoryService
15. OperationHistoryPanel
16. IPTimelineView
17. ReportExporter (CSV + PDF)

### Sprint 5: Polish & Integration (Day 10)
18. Favorites system
19. Recent operations widget
20. Email notifications
21. Inline editing
22. Final testing & bug fixes

---

## Files to Create (New)

| File | Purpose |
|------|---------|
| `service/UserPreferencesService.java` | Preferences persistence |
| `service/NotificationService.java` | Desktop/email alerts |
| `service/IPHistoryService.java` | IP change tracking |
| `service/ReportExporter.java` | CSV/PDF export |
| `ui/ThemeManager.java` | Dark mode management |
| `ui/KeyboardShortcutManager.java` | Global shortcuts |
| `ui/components/EnhancedTableView.java` | Advanced table |
| `ui/components/AdvancedFilterPanel.java` | Multi-filter UI |
| `ui/components/InlineEditableCell.java` | Inline editing |
| `ui/components/OperationHistoryPanel.java` | Audit viewer |
| `ui/components/IPTimelineView.java` | IP timeline |
| `ui/components/RecentOperationsWidget.java` | Quick access |
| `css/dark-theme.css` | Dark mode styles |

## Files to Update (Existing)

| File | Changes |
|------|---------|
| `MainController.java` | Integrate all features |
| `TableViewStyler.java` | Add row coloring |
| `MtaControlApp.java` | Theme initialization |
| `OperationManager.java` | Hook notifications |
| `aws-theme.css` | Dark mode variables |

---

## Dependencies to Add

```xml
<!-- pom.xml additions -->

<!-- PDF generation -->
<dependency>
    <groupId>com.itextpdf</groupId>
    <artifactId>itext7-core</artifactId>
    <version>7.2.5</version>
</dependency>

<!-- Email (JavaMail) -->
<dependency>
    <groupId>com.sun.mail</groupId>
    <artifactId>javax.mail</artifactId>
    <version>1.6.2</version>
</dependency>
```

---

## Success Criteria

- [ ] Dark mode toggle works instantly without restart
- [ ] Column visibility changes persist across sessions
- [ ] Ctrl+R refreshes, Delete releases, Ctrl+C copies
- [ ] Right-click shows rich context menu
- [ ] Shift+Click selects range of rows
- [ ] Search is instant (<200ms)
- [ ] Filter panel supports multiple criteria
- [ ] "Select all with PTR" works correctly
- [ ] Row colors reflect IP health status
- [ ] Desktop notifications appear on operation completion
- [ ] Operation history shows last 30 days
- [ ] IP timeline shows complete history
- [ ] CSV export includes all filtered data
- [ ] PDF report is professionally formatted
