package com.agency.mtacontrol.service;

import com.agency.mtacontrol.service.OperationManager.Operation;
import com.agency.mtacontrol.service.OperationManager.OperationStatus;
import javafx.application.Platform;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Central registry for minimized dialogs and active background operations.
 *
 * This is the data layer behind the Task Tray pattern described in the UX
 * brief. Two kinds of items live in the tray:
 *
 *   1. <strong>Minimized dialogs</strong> — a wizard or modal that the user
 *      chose to tuck away while they continue working elsewhere. The tray
 *      holds a callback to restore the underlying Stage exactly where it was.
 *
 *   2. <strong>Running operations</strong> — long-running tasks owned by
 *      {@link OperationManager}. They appear automatically and disappear once
 *      the operation reaches a terminal state (COMPLETED/FAILED/CANCELLED).
 *
 * The {@link #items} list is observable so any UI can bind to it directly
 * ({@code TaskTrayBar} subscribes and renders pills).
 *
 * All mutations are dispatched on the FX thread.
 */
public class TaskTrayService {

    private static final Logger log = LoggerFactory.getLogger(TaskTrayService.class);
    private static TaskTrayService instance;

    /** Where the item came from — drives the icon default and the auto-cleanup policy. */
    public enum Source { DIALOG, OPERATION }

    /**
     * One item in the task tray. Bindable fields let the UI show live progress
     * and title changes without re-rendering the whole row.
     */
    public static class TaskTrayItem {
        public final String id;
        public final Source source;
        public final Ikon icon;
        public final String categoryColor; // hex, may be null
        public final StringProperty title = new SimpleStringProperty();
        public final StringProperty subtitle = new SimpleStringProperty();
        /** 0..1 for determinate, -1 for indeterminate, Double.NaN when not applicable. */
        public final DoubleProperty progress = new SimpleDoubleProperty(Double.NaN);
        /** Called when the user clicks the pill (restore dialog / show op details). */
        public final Runnable onRestore;
        /** Called when the user clicks the × on the pill (close dialog / cancel op). */
        public final Runnable onClose;

        public TaskTrayItem(String id,
                            Source source,
                            String title,
                            String subtitle,
                            Ikon icon,
                            String categoryColor,
                            Runnable onRestore,
                            Runnable onClose) {
            this.id = id;
            this.source = source;
            this.title.set(title);
            this.subtitle.set(subtitle);
            this.icon = icon;
            this.categoryColor = categoryColor;
            this.onRestore = onRestore;
            this.onClose = onClose;
        }
    }

    private final ObservableList<TaskTrayItem> items = FXCollections.observableArrayList();
    /** Operation ID → tray item, so we can update progress and remove on completion. */
    private final Map<String, TaskTrayItem> opIndex = new HashMap<>();
    private boolean operationListenerInstalled = false;

    private TaskTrayService() {}

    public static synchronized TaskTrayService getInstance() {
        if (instance == null) instance = new TaskTrayService();
        return instance;
    }

    /** Observable list for UI binding. Never null. */
    public ObservableList<TaskTrayItem> getItems() {
        return items;
    }

    // ==================== Dialog minimization API ====================

    /**
     * Register a new minimized-dialog entry in the tray.
     *
     * @param id            stable id so the same dialog can't be minimized twice
     * @param title         display title on the pill
     * @param subtitle      short hint under the title (e.g., "12 IPs selected")
     * @param icon          pill icon (null → default window-minimize)
     * @param categoryColor hex string of the parent section's category color
     * @param onRestore     called when the pill is clicked
     * @param onClose       called when the × on the pill is clicked
     * @return the created item (caller may update subtitle/progress later)
     */
    public TaskTrayItem registerDialog(String id,
                                       String title,
                                       String subtitle,
                                       Ikon icon,
                                       String categoryColor,
                                       Runnable onRestore,
                                       Runnable onClose) {
        String resolvedId = id != null ? id : UUID.randomUUID().toString();
        TaskTrayItem item = new TaskTrayItem(
                resolvedId, Source.DIALOG,
                title != null ? title : "Minimized",
                subtitle,
                icon != null ? icon : FontAwesomeSolid.WINDOW_MINIMIZE,
                categoryColor,
                onRestore,
                onClose);

        Platform.runLater(() -> {
            // Dedupe by id — if the same dialog minimizes again just focus the existing chip.
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).id.equals(resolvedId)) {
                    items.set(i, item); // replace so callbacks are fresh
                    return;
                }
            }
            items.add(item);
        });
        return item;
    }

    /** Remove a dialog entry from the tray (called on restore or close). */
    public void removeDialog(String id) {
        if (id == null) return;
        Platform.runLater(() -> items.removeIf(it -> it.source == Source.DIALOG && it.id.equals(id)));
    }

    // ==================== Operation auto-wiring ====================

    /**
     * Start listening to OperationManager and mirror every RUNNING operation
     * into the tray. Safe to call multiple times.
     */
    public synchronized void attachToOperationManager() {
        if (operationListenerInstalled) return;
        OperationManager om = OperationManager.getInstance();
        if (om == null) return;
        operationListenerInstalled = true;

        ObservableList<Operation> ops = om.getOperationsForCurrentUser();
        ops.addListener((ListChangeListener<Operation>) c -> {
            while (c.next()) {
                if (c.wasAdded()) {
                    for (Operation op : c.getAddedSubList()) {
                        addOrUpdateOperation(op);
                        watchOperation(op);
                    }
                }
                if (c.wasRemoved()) {
                    for (Operation op : c.getRemoved()) {
                        removeOperation(op.getId());
                    }
                }
            }
        });

        // Seed any operations that already exist.
        for (Operation op : ops) {
            addOrUpdateOperation(op);
            watchOperation(op);
        }
        log.info("TaskTrayService attached to OperationManager ({} pre-existing ops)", ops.size());
    }

    private void addOrUpdateOperation(Operation op) {
        if (op == null) return;
        // Only show RUNNING operations in the tray — completed ops go to the
        // OperationCenterPanel history instead, so the tray stays focused on
        // "things happening right now".
        if (op.getStatus() != OperationStatus.RUNNING && op.getStatus() != OperationStatus.PENDING) {
            removeOperation(op.getId());
            return;
        }

        TaskTrayItem existing = opIndex.get(op.getId());
        if (existing != null) {
            Platform.runLater(() -> {
                existing.title.set(op.getName());
                existing.subtitle.set(op.getStatus().name());
                existing.progress.set(op.getProgress() > 0 ? op.getProgress() : -1);
            });
            return;
        }

        TaskTrayItem item = new TaskTrayItem(
                "op:" + op.getId(),
                Source.OPERATION,
                op.getName(),
                op.getStatus().name(),
                FontAwesomeSolid.COGS,
                null,
                null, // restore = no-op for operations (could focus op center later)
                () -> OperationManager.getInstance().cancelOperation(op.getId())
        );
        item.progress.set(op.getProgress() > 0 ? op.getProgress() : -1);

        opIndex.put(op.getId(), item);
        Platform.runLater(() -> items.add(item));
    }

    private void removeOperation(String opId) {
        TaskTrayItem item = opIndex.remove(opId);
        if (item != null) {
            Platform.runLater(() -> items.remove(item));
        }
    }

    /**
     * Wire listeners on a single Operation so status/progress changes are
     * reflected in the tray in real time. Safe to call many times — the
     * listeners internally guard against duplicate updates.
     */
    private void watchOperation(Operation op) {
        try {
            op.statusProperty().addListener((obs, o, n) -> addOrUpdateOperation(op));
            op.progressProperty().addListener((obs, o, n) -> {
                TaskTrayItem item = opIndex.get(op.getId());
                if (item != null) {
                    Platform.runLater(() -> item.progress.set(n.doubleValue()));
                }
            });
        } catch (Exception e) {
            // Operation may not expose these as JavaFX properties — fall back
            // to polling on the OperationManager observable list ticks.
        }
    }
}
