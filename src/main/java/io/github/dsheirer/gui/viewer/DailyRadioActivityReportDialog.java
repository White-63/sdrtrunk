/*
 * *****************************************************************************
 * Copyright (C) 2014-2026 Dennis Sheirer
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>
 * ****************************************************************************
 */
package io.github.dsheirer.gui.viewer;

import io.github.dsheirer.module.log.DailyRadioActivityReport;
import io.github.dsheirer.module.log.DailyRadioActivityReport.Report;
import io.github.dsheirer.module.log.DailyRadioActivityReport.Summary;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;
import javafx.concurrent.Task;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

/**
 * Daily call activity report based on existing call-event logs.
 */
public class DailyRadioActivityReportDialog
{
    private final Window mOwner;
    private final Path mLogDirectory;
    private final DatePicker mDatePicker = new DatePicker(LocalDate.now());
    private final TableView<Summary> mTable = new TableView<>();
    private final Label mStatus = new Label("Choose a date and load the event logs.");
    private final Button mLoadButton = new Button("Load Report");
    private final Button mExportButton = new Button("Export CSV...");
    private Report mReport = new Report(List.of(), 0, 0);
    private LocalDate mReportDate;

    public DailyRadioActivityReportDialog(Window owner, Path logDirectory)
    {
        mOwner = owner;
        mLogDirectory = logDirectory;
    }

    public void show()
    {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Daily Radio Activity Report");
        dialog.setHeaderText("Summarize calls recorded in event logs");

        if(mOwner != null)
        {
            dialog.initOwner(mOwner);
        }

        createColumns();
        mTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        mTable.setPlaceholder(new Label("No call activity loaded"));
        VBox.setVgrow(mTable, Priority.ALWAYS);
        mLoadButton.setOnAction(event -> loadReport());
        mExportButton.setDisable(true);
        mExportButton.setOnAction(event -> exportReport());
        mDatePicker.valueProperty().addListener((observable, oldValue, newValue) ->
            mExportButton.setDisable(mReport.summaries().isEmpty() || newValue == null ||
                !newValue.equals(mReportDate)));
        mDatePicker.setMaxWidth(Double.MAX_VALUE);

        HBox controls = new HBox(8, new Label("Date:"), mDatePicker, mLoadButton, mExportButton);
        BorderPane content = new BorderPane(mTable);
        content.setTop(controls);
        content.setBottom(mStatus);
        BorderPane.setMargin(controls, new Insets(0, 0, 8, 0));
        BorderPane.setMargin(mStatus, new Insets(8, 0, 0, 0));
        content.setPadding(new Insets(10));
        content.setPrefSize(1000, 520);

        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(new ButtonType("Close", ButtonBar.ButtonData.CANCEL_CLOSE));
        dialog.show();
    }

    private void createColumns()
    {
        addColumn("Protocol", Summary::protocol, 80);
        addColumn("Radio ID", Summary::radioId, 120);
        addColumn("Talkgroup", Summary::talkgroupId, 120);
        addColumn("Calls", summary -> String.valueOf(summary.calls()), 55);
        addColumn("Encrypted", summary -> String.valueOf(summary.encryptedCalls()), 75);
        addColumn("Group Calls", summary -> String.valueOf(summary.groupCalls()), 85);
        addColumn("Duration (s)", summary -> String.format("%.1f", summary.totalDurationMs() / 1000.0), 85);
        addColumn("First Seen", Summary::firstSeen, 145);
        addColumn("Last Seen", Summary::lastSeen, 145);
    }

    private void addColumn(String name, Function<Summary,String> value, double width)
    {
        TableColumn<Summary,String> column = new TableColumn<>(name);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        mTable.getColumns().add(column);
    }

    private void loadReport()
    {
        LocalDate date = mDatePicker.getValue();

        if(date == null)
        {
            showAlert(Alert.AlertType.WARNING, "Choose a date", "Select the day to include in the report.");
            return;
        }

        mLoadButton.setDisable(true);
        mExportButton.setDisable(true);
        mStatus.setText("Reading call-event logs...");

        Task<Report> task = new Task<>()
        {
            @Override
            protected Report call() throws IOException
            {
                return DailyRadioActivityReport.read(mLogDirectory, date);
            }
        };
        task.setOnSucceeded(event -> {
            mReport = task.getValue();
            mReportDate = date;
            mTable.getItems().setAll(mReport.summaries());
            mLoadButton.setDisable(false);
            mExportButton.setDisable(mReport.summaries().isEmpty());
            mStatus.setText(statusText(mReport, date));
        });
        task.setOnFailed(event -> {
            mLoadButton.setDisable(false);
            mStatus.setText("Could not read the call-event logs.");
            Throwable error = task.getException();
            showAlert(Alert.AlertType.ERROR, "Report could not be loaded",
                error != null ? error.getMessage() : "An unknown error occurred while reading event logs.");
        });

        Thread worker = new Thread(task, "daily-radio-activity-report");
        worker.setDaemon(true);
        worker.start();
    }

    private String statusText(Report report, LocalDate date)
    {
        if(report.summaries().isEmpty())
        {
            return report.filesScanned() == 0 ? "No call-event logs found. Enable call-event logging in Playlist " +
                "Editor to collect activity." : "No calls were logged for " + date + ".";
        }

        return report.summaries().size() + " radio/talkgroup summaries from " + report.filesScanned() +
            " log file(s)." + (report.invalidTimestamps() > 0 ?
            " " + report.invalidTimestamps() + " record(s) had unreadable timestamps and were skipped." : "");
    }

    private void exportReport()
    {
        if(mReport.summaries().isEmpty())
        {
            return;
        }

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export Daily Radio Activity");
        chooser.setInitialFileName("radio-activity-" + mReportDate + ".csv");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        java.io.File file = chooser.showSaveDialog(mOwner);

        if(file != null)
        {
            try(CSVPrinter printer = new CSVPrinter(Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8),
                CSVFormat.DEFAULT.builder().setHeader("REPORT_DATE", "PROTOCOL", "RADIO_ID", "TALKGROUP_ID", "CALLS",
                    "ENCRYPTED_CALLS", "GROUP_CALLS", "TOTAL_DURATION_MS", "FIRST_SEEN", "LAST_SEEN").build()))
            {
                for(Summary summary: mReport.summaries())
                {
                    printer.printRecord(mReportDate, summary.protocol(), summary.radioId(), summary.talkgroupId(),
                        summary.calls(), summary.encryptedCalls(), summary.groupCalls(), summary.totalDurationMs(),
                        summary.firstSeen(), summary.lastSeen());
                }
            }
            catch(IOException e)
            {
                showAlert(Alert.AlertType.ERROR, "Export failed", e.toString());
            }
        }
    }

    private void showAlert(Alert.AlertType type, String title, String message)
    {
        Alert alert = new Alert(type, message, ButtonType.OK);
        alert.setTitle(title);
        alert.setHeaderText(title);

        if(mOwner != null)
        {
            alert.initOwner(mOwner);
        }

        alert.showAndWait();
    }
}
