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
package io.github.dsheirer.module.log;

import io.github.dsheirer.module.decode.event.DecodeEventType;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/**
 * Aggregates daily radio and talkgroup activity from existing call-event CSV logs.
 */
public final class DailyRadioActivityReport
{
    private static final String LOG_SUFFIX = "_call_events.log";
    private static final Set<String> CALL_EVENTS = DecodeEventType.VOICE_CALL_EVENTS.stream()
        .map(DecodeEventType::getLabel)
        .collect(java.util.stream.Collectors.toUnmodifiableSet());
    private static final List<DateTimeFormatter> TIMESTAMP_FORMATS = List.of(
        DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("uuuu:MM:dd:HH:mm:ss"),
        DateTimeFormatter.ofPattern("uuuu:MM:dd:HH:mm:ss.SSS"));
    private static final DateTimeFormatter REPORT_TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");
    private static final CSVFormat CSV_FORMAT = CSVFormat.DEFAULT.builder()
        .setHeader()
        .setSkipHeaderRecord(true)
        .setIgnoreEmptyLines(true)
        .build();

    private DailyRadioActivityReport()
    {
    }

    /**
     * Reads call-event logs for the selected local date.
     * @param directory event log directory
     * @param date day to summarize
     * @return report and source-log counts
     * @throws IOException if a log cannot be read or contains an invalid call record
     */
    public static Report read(Path directory, LocalDate date) throws IOException
    {
        Map<Key,Aggregate> activity = new TreeMap<>(Comparator.comparing(Key::protocol)
            .thenComparing(Key::radioId).thenComparing(Key::talkgroupId));
        int filesScanned = 0;
        int invalidTimestamps = 0;

        if(!Files.exists(directory))
        {
            return new Report(List.of(), 0, 0);
        }

        if(!Files.isDirectory(directory))
        {
            throw new IOException("Event log path is not a directory: " + directory);
        }

        try(Stream<Path> files = Files.list(directory))
        {
            for(Path file: files.filter(path -> path.getFileName().toString().endsWith(LOG_SUFFIX))
                .sorted().toList())
            {
                filesScanned++;

                try(Reader reader = Files.newBufferedReader(file, Charset.defaultCharset());
                    CSVParser parser = CSVParser.parse(reader, CSV_FORMAT))
                {
                    for(CSVRecord record: parser)
                    {
                        LocalDateTime timestamp = parseTimestamp(value(record, "TIMESTAMP"));

                        if(timestamp == null)
                        {
                            invalidTimestamps++;
                            continue;
                        }

                        if(!timestamp.toLocalDate().equals(date))
                        {
                            continue;
                        }

                        String event = value(record, "EVENT");

                        if(!CALL_EVENTS.contains(event))
                        {
                            continue;
                        }

                        String radioId = value(record, "RADIO_ID");
                        String talkgroupId = value(record, "TALKGROUP_ID");
                        String protocol = value(record, "PROTOCOL");
                        Key key = new Key(emptyAsNotReported(protocol), emptyAsNotReported(radioId),
                            emptyAsNotReported(talkgroupId));
                        long duration = parseDuration(record, file);
                        boolean encrypted = !value(record, "ENCRYPTION").isBlank();
                        boolean groupCall = "GROUP".equalsIgnoreCase(value(record, "GROUP_CALL"));
                        activity.computeIfAbsent(key, ignored -> new Aggregate())
                            .add(timestamp, duration, encrypted, groupCall);
                    }
                }
            }
        }

        List<Summary> summaries = new ArrayList<>();
        activity.forEach((key, aggregate) -> summaries.add(new Summary(key.protocol(), key.radioId(),
            key.talkgroupId(), aggregate.calls, aggregate.encryptedCalls, aggregate.groupCalls,
            aggregate.totalDurationMs, aggregate.firstSeen.format(REPORT_TIMESTAMP_FORMAT),
            aggregate.lastSeen.format(REPORT_TIMESTAMP_FORMAT))));
        return new Report(summaries, filesScanned, invalidTimestamps);
    }

    private static String value(CSVRecord record, String column)
    {
        return record.isMapped(column) && record.isSet(column) ? record.get(column).trim() : "";
    }

    private static String emptyAsNotReported(String value)
    {
        return value.isBlank() ? "Not reported" : value;
    }

    private static LocalDateTime parseTimestamp(String value)
    {
        for(DateTimeFormatter formatter: TIMESTAMP_FORMATS)
        {
            try
            {
                return LocalDateTime.parse(value, formatter);
            }
            catch(DateTimeParseException ignored)
            {
                // Try the next timestamp format used by the event logger.
            }
        }

        return null;
    }

    private static long parseDuration(CSVRecord record, Path file) throws IOException
    {
        String duration = value(record, "DURATION_MS");

        if(duration.isBlank())
        {
            return 0;
        }

        try
        {
            return Math.max(0, Long.parseLong(duration));
        }
        catch(NumberFormatException e)
        {
            throw new IOException("Invalid call duration in event log " + file.getFileName() + ": " + duration, e);
        }
    }

    public record Report(List<Summary> summaries, int filesScanned, int invalidTimestamps)
    {
        public Report
        {
            summaries = List.copyOf(summaries);
        }
    }

    public record Summary(String protocol, String radioId, String talkgroupId, int calls, int encryptedCalls,
                         int groupCalls, long totalDurationMs, String firstSeen, String lastSeen)
    {
    }

    private record Key(String protocol, String radioId, String talkgroupId)
    {
    }

    private static class Aggregate
    {
        private int calls;
        private int encryptedCalls;
        private int groupCalls;
        private long totalDurationMs;
        private LocalDateTime firstSeen;
        private LocalDateTime lastSeen;

        private void add(LocalDateTime timestamp, long duration, boolean encrypted, boolean groupCall)
        {
            calls++;
            encryptedCalls += encrypted ? 1 : 0;
            groupCalls += groupCall ? 1 : 0;
            totalDurationMs += duration;
            firstSeen = firstSeen == null || timestamp.isBefore(firstSeen) ? timestamp : firstSeen;
            lastSeen = lastSeen == null || timestamp.isAfter(lastSeen) ? timestamp : lastSeen;
        }
    }
}
