package com.agency.mtacontrol.ui;

import javafx.scene.control.ListView;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;

/**
 * Adds drag-and-drop row reordering to TableView and ListView.
 *
 * Usage for TableView:
 *   DragReorderSupport.enableForTable(myTableView);
 *
 * Usage for ListView:
 *   DragReorderSupport.enableForList(myListView);
 *
 * Users can drag rows up/down to reorder. Visual feedback uses opacity change
 * during drag and the drop position is highlighted by a brief flash.
 *
 * Optional: pass a callback that fires after reorder completes — useful for
 * persisting the new order.
 */
public class DragReorderSupport {

    private DragReorderSupport() {}

    /**
     * Enable drag-to-reorder on a TableView. Items in the underlying list are
     * physically swapped when a row is dropped.
     *
     * @param table        the table to enable reordering on
     * @param onReorder    optional callback fired after a successful reorder
     *                     (e.g., to persist the new order). Can be null.
     */
    public static <T> void enableForTable(TableView<T> table, Runnable onReorder) {
        table.setRowFactory(tv -> {
            TableRow<T> row = new TableRow<>();

            row.setOnDragDetected(event -> {
                if (row.isEmpty()) return;
                Integer index = row.getIndex();
                Dragboard db = row.startDragAndDrop(TransferMode.MOVE);
                db.setDragView(row.snapshot(null, null));
                ClipboardContent cc = new ClipboardContent();
                cc.put(javafx.scene.input.DataFormat.PLAIN_TEXT, String.valueOf(index));
                db.setContent(cc);
                row.setOpacity(0.4);
                event.consume();
            });

            row.setOnDragOver(event -> {
                Dragboard db = event.getDragboard();
                if (db.hasString() && row.getIndex() != tryParseInt(db.getString())) {
                    event.acceptTransferModes(TransferMode.MOVE);
                    event.consume();
                }
            });

            row.setOnDragEntered(event -> {
                if (event.getDragboard().hasString() && !row.isEmpty()) {
                    row.setStyle("-fx-background-color: rgba(59, 130, 246, 0.15);");
                }
            });

            row.setOnDragExited(event -> {
                row.setStyle("");
            });

            row.setOnDragDropped(event -> {
                Dragboard db = event.getDragboard();
                if (!db.hasString()) {
                    event.consume();
                    return;
                }

                int draggedIdx = tryParseInt(db.getString());
                if (draggedIdx < 0 || draggedIdx >= table.getItems().size()) {
                    event.consume();
                    return;
                }

                T draggedItem = table.getItems().remove(draggedIdx);
                int dropIdx = row.isEmpty() ? table.getItems().size() : row.getIndex();
                table.getItems().add(dropIdx, draggedItem);

                event.setDropCompleted(true);
                table.getSelectionModel().clearSelection();
                table.getSelectionModel().select(dropIdx);

                if (onReorder != null) {
                    onReorder.run();
                }

                event.consume();
            });

            row.setOnDragDone(event -> {
                row.setOpacity(1.0);
                row.setStyle("");
            });

            return row;
        });
    }

    /**
     * Enable drag-to-reorder on a TableView (no callback).
     */
    public static <T> void enableForTable(TableView<T> table) {
        enableForTable(table, null);
    }

    /**
     * Enable drag-to-reorder on a ListView. Preserves any existing cell factory
     * by wrapping it — if the list already has a custom cell factory, drag handlers
     * are installed on top of each produced cell.
     */
    public static <T> void enableForList(ListView<T> list, Runnable onReorder) {
        javafx.util.Callback<ListView<T>, javafx.scene.control.ListCell<T>> existingFactory = list.getCellFactory();

        list.setCellFactory(lv -> {
            javafx.scene.control.ListCell<T> cell;
            if (existingFactory != null) {
                cell = existingFactory.call(lv);
            } else {
                cell = new javafx.scene.control.ListCell<>() {
                    @Override
                    protected void updateItem(T item, boolean empty) {
                        super.updateItem(item, empty);
                        setText(empty || item == null ? null : item.toString());
                    }
                };
            }

            cell.setOnDragDetected(event -> {
                if (cell.isEmpty()) return;
                Dragboard db = cell.startDragAndDrop(TransferMode.MOVE);
                db.setDragView(cell.snapshot(null, null));
                ClipboardContent cc = new ClipboardContent();
                cc.put(javafx.scene.input.DataFormat.PLAIN_TEXT, String.valueOf(cell.getIndex()));
                db.setContent(cc);
                cell.setOpacity(0.4);
                event.consume();
            });

            cell.setOnDragOver(event -> {
                Dragboard db = event.getDragboard();
                if (db.hasString() && cell.getIndex() != tryParseInt(db.getString())) {
                    event.acceptTransferModes(TransferMode.MOVE);
                    event.consume();
                }
            });

            cell.setOnDragEntered(event -> {
                if (event.getDragboard().hasString() && !cell.isEmpty()) {
                    cell.setStyle("-fx-background-color: rgba(59, 130, 246, 0.15);");
                }
            });

            cell.setOnDragExited(event -> cell.setStyle(""));

            cell.setOnDragDropped(event -> {
                Dragboard db = event.getDragboard();
                if (!db.hasString()) {
                    event.consume();
                    return;
                }

                int draggedIdx = tryParseInt(db.getString());
                if (draggedIdx < 0 || draggedIdx >= list.getItems().size()) {
                    event.consume();
                    return;
                }

                T draggedItem = list.getItems().remove(draggedIdx);
                int dropIdx = cell.isEmpty() ? list.getItems().size() : cell.getIndex();
                list.getItems().add(dropIdx, draggedItem);

                event.setDropCompleted(true);
                list.getSelectionModel().clearSelection();
                list.getSelectionModel().select(dropIdx);

                if (onReorder != null) {
                    onReorder.run();
                }

                event.consume();
            });

            cell.setOnDragDone(event -> {
                cell.setOpacity(1.0);
                cell.setStyle("");
            });

            return cell;
        });
    }

    public static <T> void enableForList(ListView<T> list) {
        enableForList(list, null);
    }

    private static int tryParseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return -1;
        }
    }
}
