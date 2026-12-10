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
package io.github.dsheirer.source.tuner.ui;

import io.github.dsheirer.controller.channel.Channel;
import io.github.dsheirer.controller.channel.ChannelException;
import io.github.dsheirer.module.decode.p25.phase1.DecodeConfigP25Phase1;
import io.github.dsheirer.playlist.PlaylistManager;
import io.github.dsheirer.source.config.SourceConfigTuner;
import io.github.dsheirer.source.tuner.manager.TunerManager;
import java.util.List;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.layout.GridPane;
import javafx.stage.Window;

/**
 * Guided setup for a single-frequency APCO P25 Phase 1 channel.
 */
public class OttawaP25QuickSetupDialog
{
    private static final String AUTOMATIC_TUNER = "Automatic";

    private final Window mOwner;
    private final TunerManager mTunerManager;
    private final PlaylistManager mPlaylistManager;

    public OttawaP25QuickSetupDialog(Window owner, TunerManager tunerManager, PlaylistManager playlistManager)
    {
        mOwner = owner;
        mTunerManager = tunerManager;
        mPlaylistManager = playlistManager;
    }

    public void show()
    {
        List<String> tunerNames = mTunerManager.getPreferredTunerNames();

        if(tunerNames.isEmpty())
        {
            showAlert(Alert.AlertType.INFORMATION, "No tuner is ready",
                "Connect and enable an SDR tuner first. It will appear in the Tuners list when it is available.");
            return;
        }

        TextField systemField = new TextField("Ottawa P25");
        TextField siteField = new TextField();
        TextField frequencyField = new TextField();
        frequencyField.setPromptText("Exact control-channel frequency in MHz");
        frequencyField.setTextFormatter(new TextFormatter<String>(change ->
            change.getControlNewText().matches("\\d{0,3}(\\.\\d{0,5})?") ? change : null));

        ComboBox<String> tunerCombo = new ComboBox<>();
        tunerCombo.getItems().add(AUTOMATIC_TUNER);
        tunerCombo.getItems().addAll(tunerNames);
        tunerCombo.getSelectionModel().selectFirst();

        GridPane form = new GridPane();
        form.setHgap(10);
        form.setVgap(8);
        form.setPadding(new Insets(10));
        form.addRow(0, new Label("System name"), systemField);
        form.addRow(1, new Label("Site name (optional)"), siteField);
        form.addRow(2, new Label("Control channel (MHz)"), frequencyField);
        form.addRow(3, new Label("Tuner"), tunerCombo);
        form.add(new Label("Enter the exact control-channel frequency from your system's current channel plan. " +
            "The 866-868 MHz range is not itself a channel."), 0, 4, 2, 1);
        form.add(new Label("This creates a P25 Phase 1 channel and attempts to start it. " +
            "Use an 800 MHz antenna; a band-pass filter may help if nearby signals overload the receiver."), 0, 5, 2, 1);

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Ottawa P25 Quick Setup");
        dialog.setHeaderText("Set up your SDR for Ottawa P25");
        dialog.initOwner(mOwner);
        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        Button okButton = (Button)dialog.getDialogPane().lookupButton(ButtonType.OK);
        okButton.addEventFilter(ActionEvent.ACTION, event -> {
            if(!isValid(systemField.getText(), frequencyField.getText()))
            {
                event.consume();
            }
        });

        if(dialog.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK)
        {
            createChannel(systemField.getText().trim(), siteField.getText().trim(),
                Double.parseDouble(frequencyField.getText()), tunerCombo.getValue());
        }
    }

    private boolean isValid(String systemName, String frequency)
    {
        if(systemName == null || systemName.trim().isEmpty())
        {
            showAlert(Alert.AlertType.WARNING, "System name required", "Enter a name for the system.");
            return false;
        }

        try
        {
            double mhz = Double.parseDouble(frequency);

            if(mhz < 866.0 || mhz > 868.0)
            {
                showAlert(Alert.AlertType.WARNING, "Check the frequency",
                    "For this Ottawa setup, enter the exact control-channel frequency between 866 and 868 MHz.");
                return false;
            }
        }
        catch(NumberFormatException e)
        {
            showAlert(Alert.AlertType.WARNING, "Control-channel frequency required",
                "Enter the exact control-channel frequency in MHz. Do not enter a frequency range.");
            return false;
        }

        return true;
    }

    private void createChannel(String system, String site, double frequencyMhz, String tunerName)
    {
        Channel channel = new Channel("Ottawa P25 Control");
        channel.setSystem(system);
        channel.setSite(site.isEmpty() ? null : site);
        channel.setDecodeConfiguration(new DecodeConfigP25Phase1());

        SourceConfigTuner source = new SourceConfigTuner();
        source.setFrequency(Math.round(frequencyMhz * 1_000_000.0));
        source.setPreferredTuner(AUTOMATIC_TUNER.equals(tunerName) ? null : tunerName);
        channel.setSourceConfiguration(source);

        mPlaylistManager.getChannelModel().addChannel(channel);

        try
        {
            mPlaylistManager.getChannelProcessingManager().start(channel);
        }
        catch(ChannelException e)
        {
            showAlert(Alert.AlertType.WARNING, "Channel added but could not start",
                "The P25 channel was saved to your playlist, but could not start: " + e.getMessage() +
                    "\n\nOpen Playlist Editor to check the tuner, frequency, and channel settings, then try again.");
            return;
        }

        showAlert(Alert.AlertType.INFORMATION, "Ottawa P25 channel started",
            "The channel was added to your playlist and started. If no activity appears, verify the exact control " +
                "frequency and site in your system information.");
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
