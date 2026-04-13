package com.agency.mtacontrol.service.operation.view;

import com.agency.mtacontrol.service.operation.Target;
import com.agency.mtacontrol.ui.theme.AppTheme;
import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.util.Duration;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Reusable cell factories for the runner's target tables. Provides:
 * <ul>
 *   <li>{@link #statusPillCell()} — colored badge for Target.State</li>
 *   <li>{@link #dnsPillCell()} — colored pill for DNS status strings (SET/CREATED/FAILED/PENDING)</li>
 *   <li>{@link #copyableCell()} — click-to-copy with tooltip flash</li>
 *   <li>{@link #copyableAttributeCell(String)} — attribute-bound + click-to-copy</li>
 * </ul>
 *
 * Patterns inspired by Vercel (status pills), Stripe (copy on click),
 * and Grafana (metric badges).
 */
public final class CellFactories {

    private CellFactories() {}

    // ==================== Status pill (Target.State) ====================

    /**
     * Colored badge cell for {@link Target.State}. Replaces plain text with
     * a pill label: SUCCESS=green, FAILED=red, RUNNING=blue pulse,
     * QUEUED=gray, SKIPPED=slate, RETRYING=amber.
     */
    public static <S> TableCell<S, Target.State> statusPillCell() {
        return new TableCell<>() {
            private final Label pill = new Label();
            {
                pill.setAlignment(Pos.CENTER);
                pill.setMinWidth(80);
                pill.setStyle("-fx-background-radius: 12; -fx-padding: 3 10; "
                        + "-fx-font-size: 10px; -fx-font-weight: 700;");
            }

            @Override
            protected void updateItem(Target.State item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    return;
                }
                pill.setText(item.name());
                pill.setStyle(switch (item) {
                    case SUCCESS -> pillStyle("#DCFCE7", "#166534");
                    case FAILED -> pillStyle("#FEE2E2", "#B91C1C");
                    case RUNNING -> pillStyle("#DBEAFE", "#1E40AF");
                    case QUEUED -> pillStyle("#F1F5F9", "#475569");
                    case SKIPPED -> pillStyle("#F1F5F9", "#64748B");
                    case RETRYING -> pillStyle("#FEF3C7", "#B45309");
                });
                setGraphic(pill);
            }
        };
    }

    // ==================== DNS status pill ====================

    /**
     * Colored pill for DNS-related status strings: SET, CREATED, PASS → green;
     * FAILED, LISTED → red; PENDING → gray; CLEAN → green.
     */
    public static <S> TableCell<S, String> dnsPillCell() {
        return new TableCell<>() {
            private final Label pill = new Label();
            {
                pill.setAlignment(Pos.CENTER);
                pill.setMinWidth(70);
                pill.setStyle("-fx-background-radius: 12; -fx-padding: 2 8; "
                        + "-fx-font-size: 10px; -fx-font-weight: 700;");
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || item.isBlank()) {
                    setGraphic(null);
                    return;
                }
                pill.setText(item);
                String upper = item.toUpperCase();
                if (upper.contains("SUCCESS") || upper.contains("SET") || upper.contains("CREATED")
                        || upper.contains("PASS") || upper.contains("CLEAN") || upper.contains("YES")) {
                    pill.setStyle(pillStyle("#DCFCE7", "#166534"));
                } else if (upper.contains("FAIL") || upper.contains("LISTED") || upper.contains("NO")
                        || upper.contains("MISSING")) {
                    pill.setStyle(pillStyle("#FEE2E2", "#B91C1C"));
                } else if (upper.contains("PENDING") || upper.contains("QUEUED")) {
                    pill.setStyle(pillStyle("#F1F5F9", "#475569"));
                } else if (upper.contains("PARTIAL") || upper.contains("WARN")) {
                    pill.setStyle(pillStyle("#FEF3C7", "#B45309"));
                } else {
                    pill.setStyle(pillStyle("#F1F5F9", "#475569"));
                }
                setGraphic(pill);
            }
        };
    }

    // ==================== Copyable cell ====================

    /**
     * Cell that copies its text value to clipboard on click, with a brief
     * "Copied!" tooltip flash. Shows a small copy icon on hover.
     */
    public static <S> TableCell<S, String> copyableCell() {
        return new TableCell<>() {
            private final HBox container = new HBox(4);
            private final Label textLabel = new Label();
            private final FontIcon copyIcon = new FontIcon(FontAwesomeSolid.COPY);
            {
                copyIcon.setIconSize(9);
                copyIcon.setOpacity(0);
                copyIcon.getStyleClass().add("copy-icon");
                container.setAlignment(Pos.CENTER_LEFT);
                container.getChildren().addAll(textLabel, copyIcon);

                // Show copy icon on hover
                container.setOnMouseEntered(e -> copyIcon.setOpacity(0.4));
                container.setOnMouseExited(e -> copyIcon.setOpacity(0));

                // Click to copy
                container.setOnMouseClicked(e -> {
                    if (e.getButton() == MouseButton.PRIMARY && textLabel.getText() != null
                            && !textLabel.getText().isBlank()) {
                        ClipboardContent content = new ClipboardContent();
                        content.putString(textLabel.getText());
                        Clipboard.getSystemClipboard().setContent(content);
                        showCopiedFlash();
                    }
                });
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    return;
                }
                textLabel.setText(item);
                setGraphic(container);
                setTooltip(new Tooltip(item));
            }

            private void showCopiedFlash() {
                Tooltip copied = new Tooltip("Copied!");
                copied.setAutoHide(true);
                copied.setStyle("-fx-background-color: " + AppTheme.SUCCESS + "; -fx-text-fill: white; "
                        + "-fx-font-size: 11px; -fx-background-radius: 4;");

                // Show near the cell
                var bounds = container.localToScreen(container.getBoundsInLocal());
                if (bounds != null) {
                    copied.show(container, bounds.getMinX(), bounds.getMinY() - 25);
                    PauseTransition hide = new PauseTransition(Duration.millis(800));
                    hide.setOnFinished(e -> copied.hide());
                    hide.play();
                }
            }
        };
    }

    // ==================== Helpers ====================

    private static String pillStyle(String bg, String text) {
        return "-fx-background-color: " + bg + "; -fx-text-fill: " + text
                + "; -fx-background-radius: 12; -fx-padding: 3 10; "
                + "-fx-font-size: 10px; -fx-font-weight: 700;";
    }
}
