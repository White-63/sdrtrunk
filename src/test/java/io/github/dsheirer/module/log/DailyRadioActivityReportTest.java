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

import io.github.dsheirer.module.log.DailyRadioActivityReport.Report;
import io.github.dsheirer.module.log.DailyRadioActivityReport.Summary;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DailyRadioActivityReportTest
{
    @TempDir
    Path mTempDirectory;

    @Test
    void aggregatesSelectedDayCallActivity() throws Exception
    {
        Path log = mTempDirectory.resolve("Ottawa_call_events.log");
        Files.writeString(log, """
            TIMESTAMP,DURATION_MS,PROTOCOL,EVENT,RADIO_ID,TALKGROUP_ID,GROUP_CALL,ENCRYPTION
            2026:12:10:14:30:01,1000,APCO25,Group Call,123456,1001,GROUP,
            2026:12:10:14:31:02,1500,APCO25,Encrypted Group Call,123456,1001,GROUP,[LOCK] AES-256
            2026:12:10:14:33:03,500,DMR,Call,654321,2001,,
            2026:12:10:14:34:03,750,NXDN,Group Call,777111,3001,GROUP,
            2026:12:10:14:35:03,800,Motorola Type II,Group Call,888222,4001,GROUP,
            2026:12:10:14:36:03,900,APCO-25 P2,Call,555444,5001,,
            2026:12:10:14:32:03,0,APCO25,EMERGENCY,123456,1001,,
            2026:12:09:14:32:03,500,APCO25,Group Call,123456,1001,GROUP,
            """);

        Report report = DailyRadioActivityReport.read(mTempDirectory, LocalDate.of(2026, 12, 10));

        assertEquals(1, report.filesScanned());
        assertEquals(0, report.invalidTimestamps());
        assertEquals(5, report.summaries().size());

        Summary p25 = report.summaries().stream()
            .filter(summary -> "APCO25".equals(summary.protocol())).findFirst().orElseThrow();
        assertEquals("123456", p25.radioId());
        assertEquals("1001", p25.talkgroupId());
        assertEquals(2, p25.calls());
        assertEquals(1, p25.encryptedCalls());
        assertEquals(2, p25.groupCalls());
        assertEquals(2500, p25.totalDurationMs());
        assertEquals("2026-12-10 14:30:01", p25.firstSeen());
        assertEquals("2026-12-10 14:31:02", p25.lastSeen());

        assertEquals(Set.of("APCO25", "APCO-25 P2", "DMR", "NXDN", "Motorola Type II"),
            report.summaries().stream().map(Summary::protocol).collect(java.util.stream.Collectors.toSet()));
    }
}
