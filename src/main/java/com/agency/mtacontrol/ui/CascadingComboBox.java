package com.agency.mtacontrol.ui;

import javafx.collections.FXCollections;
import javafx.scene.control.ComboBox;

import java.util.function.Function;

/**
 * Wires two ComboBoxes together so the second is automatically populated and reset
 * when the first changes. Supports arbitrary chaining (parent → child → grandchild).
 *
 * Usage — link Provider → Region → Availability Zone:
 *
 *   ComboBox<Provider> providerCombo = new ComboBox<>();
 *   ComboBox<Region> regionCombo = new ComboBox<>();
 *   ComboBox<Az> azCombo = new ComboBox<>();
 *
 *   CascadingComboBox.link(providerCombo, regionCombo, provider -&gt; provider.getRegions());
 *   CascadingComboBox.link(regionCombo, azCombo, region -&gt; region.getAzs());
 *
 * When the provider changes, regionCombo is repopulated and azCombo is cleared.
 * When a region is selected, azCombo is repopulated.
 *
 * Selection state is reset on each parent change unless `preserveSelection` is true
 * and the previous value still exists in the new options.
 */
public class CascadingComboBox {

    private CascadingComboBox() {}

    /**
     * Link a child combo box to a parent. Whenever the parent's value changes, the
     * child's items are replaced via the provider function.
     *
     * @param parent          the source combo
     * @param child           the dependent combo to be repopulated
     * @param childProvider   function to get child options for a parent value (may return null)
     * @param <P>             parent value type
     * @param <C>             child value type
     */
    public static <P, C> void link(ComboBox<P> parent, ComboBox<C> child,
                                    Function<P, java.util.Collection<C>> childProvider) {
        link(parent, child, childProvider, false);
    }

    /**
     * Link with option to preserve the current selection if still valid in new options.
     */
    public static <P, C> void link(ComboBox<P> parent, ComboBox<C> child,
                                    Function<P, java.util.Collection<C>> childProvider,
                                    boolean preserveSelection) {
        parent.valueProperty().addListener((obs, oldVal, newVal) -> {
            C previousChild = preserveSelection ? child.getValue() : null;

            if (newVal == null) {
                child.getItems().clear();
                child.setValue(null);
                return;
            }

            java.util.Collection<C> options = childProvider.apply(newVal);
            if (options == null) {
                child.getItems().clear();
                child.setValue(null);
                return;
            }

            child.setItems(FXCollections.observableArrayList(options));

            // Restore previous selection if still valid, else clear
            if (previousChild != null && options.contains(previousChild)) {
                child.setValue(previousChild);
            } else {
                child.setValue(null);
            }
        });

        // Initial population if parent already has a value
        if (parent.getValue() != null) {
            java.util.Collection<C> initial = childProvider.apply(parent.getValue());
            if (initial != null) {
                child.setItems(FXCollections.observableArrayList(initial));
            }
        }
    }

    /**
     * Builder pattern for setting up multi-level cascades fluently.
     *
     *   CascadingComboBox.cascade(providerCombo)
     *       .then(regionCombo, p -&gt; p.getRegions())
     *       .then(azCombo, r -&gt; r.getAzs())
     *       .build();
     */
    public static <T> Cascade<T> cascade(ComboBox<T> root) {
        return new Cascade<>(root);
    }

    public static class Cascade<T> {
        private final ComboBox<T> current;

        Cascade(ComboBox<T> current) {
            this.current = current;
        }

        public <C> Cascade<C> then(ComboBox<C> child, Function<T, java.util.Collection<C>> provider) {
            link(current, child, provider, false);
            return new Cascade<>(child);
        }

        public <C> Cascade<C> thenPreserving(ComboBox<C> child, Function<T, java.util.Collection<C>> provider) {
            link(current, child, provider, true);
            return new Cascade<>(child);
        }

        public void build() {
            // Terminal — no-op
        }
    }
}
