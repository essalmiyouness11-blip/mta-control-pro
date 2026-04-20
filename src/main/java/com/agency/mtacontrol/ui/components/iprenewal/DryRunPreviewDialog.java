package com.agency.mtacontrol.ui.components.iprenewal;

import com.agency.mtacontrol.ui.theme.AppTheme;
import com.agency.mtacontrol.ui.theme.StyleUtils;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Dry-run preview dialog — shows the user exactly which DNS records will be
 * created, modified, or deleted, and which IPs will be released/allocated
 * BEFORE they commit to the destructive operation.
 *
 * <p>Inspired by {@code terraform plan} and Kubernetes dry-run output.
 * Returns {@code true} if the user confirmed, {@code false} otherwise.
 */
public class DryRunPreviewDialog {

    private DryRunPreviewDialog() {}

    /** Row in the preview table: one per planned change. */
    public static class ChangeRow {
        public final SimpleStringProperty action = new SimpleStringProperty();
        public final SimpleStringProperty target = new SimpleStringProperty();
        public final SimpleStringProperty recordType = new SimpleStringProperty();
        public final SimpleStringProperty value = new SimpleStringProperty();

        public ChangeRow(String action, String target, String recordType, String value) {
            this.action.set(action);
            this.target.set(target);
            this.recordType.set(recordType);
            this.value.set(value);
        }
    }

    /**
     * Compute and show the dry-run preview. Returns true if user clicks "Proceed".
     *
     * @param model the wizard model (has ipsByInstance, rdns/spf groups)
     */
    public static boolean showAndConfirm(IPRenewalModel model) {
        List<ChangeRow> rows = computeChanges(model);

        Dialog<Boolean> dialog = new Dialog<>();
        dialog.setTitle("Dry-Run Preview — Planned Changes");
        dialog.setHeaderText(null);
        dialog.getDialogPane().setPrefWidth(820);
        dialog.getDialogPane().setPrefHeight(540);

        ButtonType proceed = new ButtonType("Proceed with Execution", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, proceed);

        // Theme
        try {
            String awsCss = DryRunPreviewDialog.class.getResource("/css/aws-theme.css") != null
                    ? DryRunPreviewDialog.class.getResource("/css/aws-theme.css").toExternalForm() : null;
            String darkCss = DryRunPreviewDialog.class.getResource("/css/dark-theme.css") != null
                    ? DryRunPreviewDialog.class.getResource("/css/dark-theme.css").toExternalForm() : null;
            if (awsCss != null) dialog.getDialogPane().getStylesheets().add(awsCss);
            if (darkCss != null) dialog.getDialogPane().getStylesheets().add(darkCss);
            dialog.getDialogPane().getStyleClass().add("bg-surface");
        } catch (Exception ignored) {}

        // Header banner
        FontIcon icon = new FontIcon(FontAwesomeSolid.CLIPBOARD_LIST);
        icon.setIconSize(18);
        try { icon.setIconColor(javafx.scene.paint.Color.web(AppTheme.PRIMARY)); } catch (Exception ignored) {}
        Label title = new Label("Review planned changes before execution");
        title.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: " + AppTheme.TEXT_PRIMARY + ";");
        Label subtitle = new Label(rows.size() + " change(s) will be applied. Destructive changes are highlighted in red.");
        subtitle.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        VBox titleBox = new VBox(2, title, subtitle);
        HBox header = new HBox(AppTheme.SPACING_SM, icon, titleBox);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(4, 0, 8, 0));

        // Table
        TableView<ChangeRow> table = new TableView<>(FXCollections.observableArrayList(rows));
        table.setStyle("-fx-font-size: 11px;");

        TableColumn<ChangeRow, String> actionCol = new TableColumn<>("Action");
        actionCol.setCellValueFactory(cd -> cd.getValue().action);
        actionCol.setPrefWidth(90);
        actionCol.setCellFactory(col -> new javafx.scene.control.TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setStyle(""); return; }
                setText(item);
                setStyle("-fx-font-weight: 700; -fx-text-fill: " + colorFor(item) + ";");
            }
        });

        TableColumn<ChangeRow, String> targetCol = new TableColumn<>("Target");
        targetCol.setCellValueFactory(cd -> cd.getValue().target);
        targetCol.setPrefWidth(180);

        TableColumn<ChangeRow, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(cd -> cd.getValue().recordType);
        typeCol.setPrefWidth(80);

        TableColumn<ChangeRow, String> valueCol = new TableColumn<>("Value / Details");
        valueCol.setCellValueFactory(cd -> cd.getValue().value);
        valueCol.setPrefWidth(430);
        valueCol.setCellFactory(col -> new javafx.scene.control.TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                setStyle(empty ? "" : "-fx-font-family: monospace;");
            }
        });

        table.getColumns().add(actionCol);
        table.getColumns().add(targetCol);
        table.getColumns().add(typeCol);
        table.getColumns().add(valueCol);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        VBox.setVgrow(table, javafx.scene.layout.Priority.ALWAYS);

        // Summary stats
        long creates = rows.stream().filter(r -> "CREATE".equals(r.action.get())).count();
        long deletes = rows.stream().filter(r -> "DELETE".equals(r.action.get())).count();
        long modifies = rows.stream().filter(r -> "MODIFY".equals(r.action.get())).count();
        Label stats = new Label(creates + " create · " + modifies + " modify · " + deletes + " delete");
        stats.setStyle("-fx-font-size: 11px; -fx-text-fill: " + AppTheme.TEXT_SECONDARY + ";");

        VBox content = new VBox(AppTheme.SPACING_SM, header, table, stats);
        content.setPadding(new Insets(12));
        dialog.getDialogPane().setContent(content);

        // Style the Proceed button
        javafx.scene.Node proceedBtn = dialog.getDialogPane().lookupButton(proceed);
        if (proceedBtn instanceof javafx.scene.control.Button b) {
            StyleUtils.applyPrimaryButton(b);
        }

        dialog.setResultConverter(btn -> btn == proceed);
        return dialog.showAndWait().orElse(false);
    }

    /** Build the list of planned changes from the model state. */
    private static List<ChangeRow> computeChanges(IPRenewalModel model) {
        List<ChangeRow> rows = new ArrayList<>();

        // IP release/allocation plan — one per selected IP
        Map<String, List<com.agency.mtacontrol.service.cloud.SecondaryIPRenewalService.SecondaryIPInfo>>
                ipsByInstance = model.ipsByInstance();
        for (String instanceId : model.getSelectedInstanceIds()) {
            var ips = ipsByInstance.get(instanceId);
            if (ips == null) continue;
            for (var ip : ips) {
                if (ip.publicIp != null && !ip.publicIp.isBlank()) {
                    rows.add(new ChangeRow("DELETE", instanceId, "Elastic IP",
                            "Release " + ip.publicIp + " (private: " + ip.privateIp + ")"));
                    rows.add(new ChangeRow("CREATE", instanceId, "Elastic IP",
                            "Allocate new IP for private " + ip.privateIp));
                }
            }
        }

        // RDNS groups — PTR records
        if (model.rdnsEnabledProperty().get()) {
            for (IPRenewalModel.RdnsGroupConfig g : model.rdnsGroups()) {
                String domain = g.manualDomain ? g.manualDomainValue
                        : (g.createNewDomain && g.newDomainName != null ? g.newDomainName + ".dedyn.io"
                        : (g.dnsDomain != null ? g.dnsDomain : "—"));
                int ipCount = g.instanceIds == null ? 0
                        : g.instanceIds.stream()
                                .mapToInt(id -> {
                                    var list = ipsByInstance.get(id);
                                    return list == null ? 0 : (int) list.stream().filter(ip -> ip.publicIp != null).count();
                                }).sum();
                rows.add(new ChangeRow("CREATE", "RDNS: " + g.name, "PTR × " + ipCount,
                        "Pattern: " + g.hostnamePattern + "." + domain));
                if (g.createNewDomain) {
                    rows.add(new ChangeRow("CREATE", "RDNS: " + g.name, "DeSec Domain",
                            g.newDomainName + ".dedyn.io"));
                }
            }
        }

        // SPF groups
        if (model.spfEnabledProperty().get()) {
            for (IPRenewalModel.SpfGroupConfig g : model.spfGroups()) {
                String domain = g.dnsDomain != null ? g.dnsDomain : "—";
                String host = (g.subdomain != null && !g.subdomain.isBlank() ? g.subdomain + "." : "") + domain;
                String dmarcHost = "_dmarc." + host;

                List<String> ips = g.instanceIds == null ? List.of()
                        : g.instanceIds.stream()
                                .flatMap(id -> {
                                    var list = ipsByInstance.get(id);
                                    return list == null ? java.util.stream.Stream.<String>empty()
                                            : list.stream().filter(ip -> ip.publicIp != null).map(ip -> ip.publicIp);
                                })
                                .distinct()
                                .toList();

                if (g.wipeOldRecords) {
                    rows.add(new ChangeRow("DELETE", "SPF: " + g.name, "A + TXT",
                            "⚠ WIPE ALL existing records at " + host));
                }

                // SPF TXT
                StringBuilder spf = new StringBuilder("v=spf1");
                for (String ip : ips) spf.append(" ip4:").append(ip);
                spf.append(" ").append(g.spfPolicy != null ? g.spfPolicy : "-all");
                rows.add(new ChangeRow("CREATE", "SPF: " + g.name, "TXT",
                        host + "  →  " + spf));

                // DMARC TXT
                StringBuilder dmarc = new StringBuilder("v=DMARC1; p=")
                        .append(g.dmarcPolicy != null ? g.dmarcPolicy : "quarantine");
                if (g.dmarcEmail != null && !g.dmarcEmail.isBlank()) {
                    dmarc.append("; rua=mailto:").append(g.dmarcEmail);
                }
                rows.add(new ChangeRow("CREATE", "SPF: " + g.name, "TXT",
                        dmarcHost + "  →  " + dmarc));

                // A records
                if (g.addARecords) {
                    int aCount = g.allIpsForARecords ? ips.size() : Math.min(g.aRecordCount, ips.size());
                    rows.add(new ChangeRow("CREATE", "SPF: " + g.name, "A × " + aCount,
                            host + "  →  " + String.join(", ",
                                    ips.subList(0, Math.min(aCount, ips.size())))));
                }
            }
        }

        return rows;
    }

    private static String colorFor(String action) {
        return switch (action) {
            case "CREATE" -> AppTheme.SUCCESS_DARK;
            case "DELETE" -> AppTheme.DANGER;
            case "MODIFY" -> AppTheme.WARNING_DARK;
            default -> AppTheme.TEXT_PRIMARY;
        };
    }
}
