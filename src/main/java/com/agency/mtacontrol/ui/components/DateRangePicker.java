package com.agency.mtacontrol.ui.components;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.geometry.Pos;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.HBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.function.BiConsumer;

/**
 * Two-DatePicker date range selector with quick-preset menu.
 *
 * Layout: [From: ____] – [To: ____] [Presets ▼]
 *
 * Built-in presets:
 * - Today
 * - Yesterday
 * - Last 7 days
 * - Last 30 days
 * - This month
 * - Last month
 * - Year to date
 *
 * Use cases: audit log filtering, report date ranges, billing periods,
 * any UI that needs a date range filter.
 *
 * Usage:
 *   DateRangePicker picker = new DateRangePicker();
 *   picker.setRange(LocalDate.now().minusDays(7), LocalDate.now());
 *   picker.setOnRangeChanged((from, to) -> reloadAuditEntries(from, to));
 */
public class DateRangePicker extends HBox {

    private final DatePicker fromPicker;
    private final DatePicker toPicker;
    private final MenuButton presetsBtn;
    private final ObjectProperty<LocalDate> fromDate = new SimpleObjectProperty<>();
    private final ObjectProperty<LocalDate> toDate = new SimpleObjectProperty<>();
    private BiConsumer<LocalDate, LocalDate> onRangeChanged;
    private boolean updating = false;

    public DateRangePicker() {
        super(8);
        setAlignment(Pos.CENTER_LEFT);

        Label fromLbl = new Label("From");
        fromLbl.getStyleClass().add("label-helper");

        fromPicker = new DatePicker();
        fromPicker.setPrefWidth(140);
        fromPicker.getStyleClass().add("styled-input");

        Label dash = new Label("—");
        dash.getStyleClass().add("label-helper");

        Label toLbl = new Label("To");
        toLbl.getStyleClass().add("label-helper");

        toPicker = new DatePicker();
        toPicker.setPrefWidth(140);
        toPicker.getStyleClass().add("styled-input");

        // Presets dropdown
        presetsBtn = new MenuButton();
        FontIcon presetIcon = new FontIcon(FontAwesomeSolid.CALENDAR_ALT);
        presetIcon.setIconSize(12);
        presetsBtn.setGraphic(presetIcon);
        presetsBtn.setText("Presets");
        presetsBtn.getStyleClass().addAll("button", "button-sm");
        buildPresetsMenu();

        getChildren().addAll(fromLbl, fromPicker, dash, toLbl, toPicker, presetsBtn);

        // Bidirectional binding to properties
        fromPicker.valueProperty().addListener((obs, old, val) -> {
            if (!updating) {
                fromDate.set(val);
                fireChanged();
            }
        });
        toPicker.valueProperty().addListener((obs, old, val) -> {
            if (!updating) {
                toDate.set(val);
                fireChanged();
            }
        });
        fromDate.addListener((obs, old, val) -> {
            if (!updating) {
                updating = true;
                fromPicker.setValue(val);
                updating = false;
            }
        });
        toDate.addListener((obs, old, val) -> {
            if (!updating) {
                updating = true;
                toPicker.setValue(val);
                updating = false;
            }
        });
    }

    private void buildPresetsMenu() {
        addPreset("Today", () -> setRangeInternal(LocalDate.now(), LocalDate.now()));
        addPreset("Yesterday", () -> {
            LocalDate y = LocalDate.now().minusDays(1);
            setRangeInternal(y, y);
        });
        addPreset("Last 7 days", () -> setRangeInternal(LocalDate.now().minusDays(6), LocalDate.now()));
        addPreset("Last 30 days", () -> setRangeInternal(LocalDate.now().minusDays(29), LocalDate.now()));
        addPreset("This month", () -> {
            LocalDate now = LocalDate.now();
            setRangeInternal(now.withDayOfMonth(1), now);
        });
        addPreset("Last month", () -> {
            LocalDate firstOfThis = LocalDate.now().withDayOfMonth(1);
            LocalDate firstOfLast = firstOfThis.minusMonths(1);
            LocalDate lastOfLast = firstOfThis.minusDays(1);
            setRangeInternal(firstOfLast, lastOfLast);
        });
        addPreset("Year to date", () -> {
            LocalDate now = LocalDate.now();
            setRangeInternal(now.withDayOfYear(1), now);
        });
    }

    private void addPreset(String label, Runnable action) {
        MenuItem item = new MenuItem(label);
        item.setOnAction(e -> action.run());
        presetsBtn.getItems().add(item);
    }

    private void setRangeInternal(LocalDate from, LocalDate to) {
        updating = true;
        fromPicker.setValue(from);
        toPicker.setValue(to);
        fromDate.set(from);
        toDate.set(to);
        updating = false;
        fireChanged();
    }

    private void fireChanged() {
        if (onRangeChanged != null) {
            onRangeChanged.accept(fromDate.get(), toDate.get());
        }
    }

    // ==================== Public API ====================

    public void setRange(LocalDate from, LocalDate to) {
        setRangeInternal(from, to);
    }

    public LocalDate getFromDate() { return fromDate.get(); }
    public LocalDate getToDate() { return toDate.get(); }
    public ObjectProperty<LocalDate> fromDateProperty() { return fromDate; }
    public ObjectProperty<LocalDate> toDateProperty() { return toDate; }

    /**
     * Get the number of days in the selected range (inclusive).
     * Returns 0 if either date is null or to < from.
     */
    public long getDayCount() {
        if (fromDate.get() == null || toDate.get() == null) return 0;
        long days = ChronoUnit.DAYS.between(fromDate.get(), toDate.get()) + 1;
        return Math.max(0, days);
    }

    public DateRangePicker setOnRangeChanged(BiConsumer<LocalDate, LocalDate> handler) {
        this.onRangeChanged = handler;
        return this;
    }
}
