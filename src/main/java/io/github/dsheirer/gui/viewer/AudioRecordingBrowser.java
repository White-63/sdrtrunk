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

import io.github.dsheirer.settings.Settings;
import io.github.dsheirer.util.DesktopLauncher;
import io.github.dsheirer.util.ThreadPool;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Browser and local playback window for completed call recordings.
 */
public class AudioRecordingBrowser extends VBox
{
    private static final Logger mLog = LoggerFactory.getLogger(AudioRecordingBrowser.class);
    private static final SimpleDateFormat DATE_FORMAT = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
    private static final DecimalFormat SIZE_FORMAT = new DecimalFormat("0.0");

    private final Settings mSettings;
    private final ObservableList<Recording> mRecordings = FXCollections.observableArrayList();
    private final TableView<Recording> mTable = new TableView<>();
    private final TextField mFilter = new TextField();
    private Clip mClip;

    public AudioRecordingBrowser(Settings settings)
    {
        mSettings = settings;
        setPadding(new Insets(8));
        setSpacing(8);

        Label heading = new Label("Recorded Calls");
        heading.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        mFilter.setPromptText("Filter recording name...");
        HBox.setHgrow(mFilter, Priority.ALWAYS);

        Button refresh = new Button("Refresh");
        refresh.setOnAction(event -> refresh());
        Button play = new Button("Play");
        play.setOnAction(event -> playSelected());
        Button stop = new Button("Stop");
        stop.setOnAction(event -> stop());
        Button openFolder = new Button("Open Folder");
        openFolder.setOnAction(event -> openFolder());

        HBox controls = new HBox(8, mFilter, refresh, play, stop, openFolder);
        controls.setAlignment(Pos.CENTER_LEFT);

        initTable();
        VBox.setVgrow(mTable, Priority.ALWAYS);
        getChildren().addAll(heading, controls, mTable);
        refresh();
    }

    private void initTable()
    {
        TableColumn<Recording,String> date = new TableColumn<>("Date / Time");
        date.setCellValueFactory(cell -> new ReadOnlyStringWrapper(DATE_FORMAT.format(new Date(
            cell.getValue().modified()))));
        date.setPrefWidth(150);

        TableColumn<Recording,String> name = new TableColumn<>("Recording");
        name.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().name()));
        name.setPrefWidth(500);

        TableColumn<Recording,String> format = new TableColumn<>("Format");
        format.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().extension().toUpperCase(
            Locale.ROOT)));
        format.setPrefWidth(70);

        TableColumn<Recording,String> size = new TableColumn<>("Size");
        size.setCellValueFactory(cell -> new ReadOnlyStringWrapper(formatSize(cell.getValue().size())));
        size.setPrefWidth(90);

        mTable.getColumns().addAll(date, name, format, size);
        mTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        mTable.setPlaceholder(new Label("No audio recordings found"));

        FilteredList<Recording> filtered = new FilteredList<>(mRecordings,
            recording -> true);
        mFilter.textProperty().addListener((observable, oldValue, value) ->
            filtered.setPredicate(recording ->
                value == null || value.isBlank() ||
                recording.name().toLowerCase(Locale.ROOT).contains(value.toLowerCase(Locale.ROOT))));
        SortedList<Recording> sorted = new SortedList<>(filtered);
        sorted.setComparator(Comparator.comparing(Recording::modified).reversed());
        sorted.comparatorProperty().bind(mTable.comparatorProperty());
        mTable.setItems(sorted);
    }

    private static String formatSize(long size)
    {
        if(size < 1024)
        {
            return size + " B";
        }

        if(size < 1024 * 1024)
        {
            return SIZE_FORMAT.format(size / 1024d) + " KB";
        }

        return SIZE_FORMAT.format(size / (1024d * 1024d)) + " MB";
    }

    public void refresh()
    {
        mRecordings.clear();
        Path directory = mSettings.getDirectorySettings().getDirectoryRecording();

        if(directory == null || !Files.isDirectory(directory))
        {
            return;
        }

        try(var files = Files.list(directory))
        {
            List<Recording> found = new ArrayList<>();
            files.filter(Files::isRegularFile)
                .filter(path -> {
                    String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                    return name.endsWith(".wav") || name.endsWith(".mp3");
                })
                .forEach(path -> {
                    try
                    {
                        found.add(new Recording(path,
                            Files.getLastModifiedTime(path).toMillis(),
                            Files.size(path)));
                    }
                    catch(Exception e)
                    {
                        mLog.debug("Unable to inspect recording [{}]", path, e);
                    }
                });
            mRecordings.addAll(found);
        }
        catch(Exception e)
        {
            mLog.warn("Unable to read recording directory [{}]", directory, e);
        }
    }

    private void playSelected()
    {
        Recording recording = mTable.getSelectionModel().getSelectedItem();

        if(recording == null)
        {
            mTable.getSelectionModel().selectFirst();
            recording = mTable.getSelectionModel().getSelectedItem();
        }

        if(recording == null)
        {
            return;
        }

        final Recording selected = recording;

        if(selected.extension().equalsIgnoreCase(".wav"))
        {
            stop();
            ThreadPool.CACHED.execute(() -> playWav(selected.path()));
        }
        else
        {
            ThreadPool.CACHED.execute(() -> {
                try
                {
                    DesktopLauncher.open(selected.path().toFile());
                }
                catch(Exception e)
                {
                    mLog.warn("Unable to open MP3 recording [{}]", selected.path(), e);
                }
            });
        }
    }

    private void playWav(Path path)
    {
        try(AudioInputStream input = AudioSystem.getAudioInputStream(path.toFile()))
        {
            Clip clip = AudioSystem.getClip();
            synchronized(this)
            {
                mClip = clip;
            }
            clip.open(input);
            clip.start();
        }
        catch(Exception e)
        {
            mLog.warn("Unable to play WAV recording [{}]", path, e);
        }
    }

    public void stop()
    {
        synchronized(this)
        {
            if(mClip != null)
            {
                mClip.stop();
                mClip.close();
                mClip = null;
            }
        }
    }

    private void openFolder()
    {
        ThreadPool.CACHED.execute(() -> {
            try
            {
                DesktopLauncher.open(mSettings.getDirectorySettings().getDirectoryRecording().toFile());
            }
            catch(Exception e)
            {
                mLog.warn("Unable to open audio recordings folder", e);
            }
        });
    }

    public record Recording(Path path, long modified, long size)
    {
        String name()
        {
            return path.getFileName().toString();
        }

        String extension()
        {
            String name = name();
            int dot = name.lastIndexOf('.');
            return dot >= 0 ? name.substring(dot) : "";
        }
    }
}
