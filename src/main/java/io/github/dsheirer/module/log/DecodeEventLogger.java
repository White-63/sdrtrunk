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

import io.github.dsheirer.alias.AliasList;
import io.github.dsheirer.alias.AliasModel;
import io.github.dsheirer.channel.IChannelDescriptor;
import io.github.dsheirer.identifier.Form;
import io.github.dsheirer.identifier.Identifier;
import io.github.dsheirer.identifier.IdentifierClass;
import io.github.dsheirer.identifier.Role;
import io.github.dsheirer.identifier.configuration.AliasListConfigurationIdentifier;
import io.github.dsheirer.identifier.configuration.FrequencyConfigurationIdentifier;
import io.github.dsheirer.identifier.encryption.EncryptionKeyIdentifier;
import io.github.dsheirer.identifier.location.LocationIdentifier;
import io.github.dsheirer.identifier.location.Point;
import io.github.dsheirer.identifier.status.UnitStatusIdentifier;
import io.github.dsheirer.identifier.status.UserStatusIdentifier;
import io.github.dsheirer.module.decode.event.IDecodeEvent;
import io.github.dsheirer.module.decode.event.IDecodeEventListener;
import io.github.dsheirer.module.decode.event.DecodeEventType;
import io.github.dsheirer.protocol.Protocol;
import io.github.dsheirer.settings.TimestampFormat;
import io.github.dsheirer.sample.Listener;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.QuoteMode;

public class DecodeEventLogger extends EventLogger implements IDecodeEventListener, Listener<IDecodeEvent>
{
    private SimpleDateFormat mTimestampFormat = TimestampFormat.TIMESTAMP_COLONS.getFormatter();
    private DecimalFormat mFrequencyFormat = new DecimalFormat("0.000000");
    private AliasList mAliasList;
    private AliasModel mAliasModel;

    /**
     * The CSV format that SDR Trunk will use to write decode event logs
     * <p>
     * It uses the standard, default CSV format (RFC 4180 and permitting empty lines) but *always* quoting cells since
     * that's what SDR Trunk has done previously when hand-crafting CSV rows.
     */
    private final CSVFormat mCsvFormat = CSVFormat.Builder.create(CSVFormat.DEFAULT)
            .setQuoteMode(QuoteMode.ALL)
            .build();

    public DecodeEventLogger(AliasModel aliasModel, Path logDirectory, String fileNameSuffix, long frequency)
    {
        super(logDirectory, fileNameSuffix, frequency);
        mAliasModel = aliasModel;
    }

    @Override
    public void receive(IDecodeEvent decodeEvent)
    {
        write(toCSV(decodeEvent));
    }

    @Override
    public String getHeader()
    {
        return getCSVHeader();
    }

    @Override
    public Listener<IDecodeEvent> getDecodeEventListener()
    {
        return this;
    }

    @Override
    public void reset()
    {
    }

    public static String getCSVHeader()
    {
        return "TIMESTAMP,DURATION_MS,PROTOCOL,EVENT,RADIO_ID,TALKGROUP_ID,GROUP_CALL,ENCRYPTION," +
            "PATCH_GROUP,UNIT_STATUS,USER_STATUS,LATITUDE,LONGITUDE,CHANNEL_NUMBER,FREQUENCY,TIMESLOT,DETAILS,EVENT_ID";
    }

    private String toCSV(IDecodeEvent event)
    {
        List<Object> cells = new ArrayList<>();

        cells.add(mTimestampFormat.format(new Date(event.getTimeStart())));
        cells.add(event.getDuration() > 0 ? event.getDuration() : "");
        cells.add(event.getProtocol());
        cells.add(event.getEventType());

        Identifier fromIdentifier = event.getIdentifierCollection().getFromIdentifier();
        if(fromIdentifier != null)
        {
            cells.add(fromIdentifier);
        }
        else
        {
            cells.add("");
        }

        Identifier toIdentifier = event.getIdentifierCollection().getToIdentifier();
        cells.add(toIdentifier != null ? toIdentifier : "");

        boolean groupCall = isGroupCall(event, toIdentifier);
        cells.add(groupCall ? "GROUP" : "");

        String encryption = "";
        for(Identifier identifier: event.getIdentifierCollection().getIdentifiers())
        {
            if(identifier instanceof EncryptionKeyIdentifier key && key.isEncrypted())
            {
                String value = key.getValue() != null ? key.getValue().toString() : null;
                encryption = value == null || value.isBlank() || value.toUpperCase().contains("UNKNOWN") ||
                    value.toUpperCase().contains("ALGORITHM ID") ?
                    "[LOCK] Encrypted/Unknown" : "[LOCK] " + value;
                break;
            }
        }

        if(encryption.isEmpty() && event.getEventType() != null &&
            event.getEventType().name().contains("ENCRYPTED"))
        {
            encryption = "[LOCK] Encrypted/Unknown";
        }

        cells.add(encryption);

        Identifier patch = event.getIdentifierCollection().getIdentifier(
            IdentifierClass.USER, Form.PATCH_GROUP, Role.TO);
        cells.add(patch != null ? "PATCH " + patch.toString() : "");

        String unitStatus = "";
        String userStatus = "";

        for(Identifier identifier: event.getIdentifierCollection().getIdentifiers())
        {
            if(identifier instanceof UnitStatusIdentifier)
            {
                unitStatus = identifier.toString();
            }
            else if(identifier instanceof UserStatusIdentifier)
            {
                userStatus = identifier.toString();
            }
        }

        cells.add(unitStatus);
        cells.add(userStatus);

        String latitude = "";
        String longitude = "";
        for(Identifier identifier: event.getIdentifierCollection().getIdentifiers(Form.LOCATION))
        {
            if(identifier instanceof LocationIdentifier location &&
                location.getValue() instanceof Point point)
            {
                latitude = Double.toString(point.getLatitude());
                longitude = Double.toString(point.getLongitude());
                break;
            }
        }
        cells.add(latitude);
        cells.add(longitude);

        IChannelDescriptor descriptor = event.getChannelDescriptor();
        cells.add(descriptor != null ? descriptor : "");

        if(descriptor != null)
        {
            cells.add(mFrequencyFormat.format(descriptor.getDownlinkFrequency() / 1e6d));
        }
        else
        {
            Identifier frequency = event.getIdentifierCollection()
                    .getIdentifier(IdentifierClass.CONFIGURATION, Form.CHANNEL_FREQUENCY, Role.ANY);

            if(frequency instanceof FrequencyConfigurationIdentifier)
            {
                cells.add(mFrequencyFormat
                        .format(((FrequencyConfigurationIdentifier)frequency).getValue() / 1e6d));

            }
            else
            {
                cells.add("");
            }
        }

        if(event.hasTimeslot())
        {
            cells.add("TS:" + event.getTimeslot());
        }
        else
        {
            cells.add("");
        }

        String details = event.getDetails();
        cells.add(details != null ? details : "");

        cells.add(event.hashCode());

        return mCsvFormat.format(cells.toArray());
    }

    private static boolean isGroupCall(IDecodeEvent event, Identifier toIdentifier)
    {
        if(event == null || toIdentifier == null)
        {
            return false;
        }

        DecodeEventType eventType = event.getEventType();

        if(eventType == DecodeEventType.CALL_UNIT_TO_UNIT ||
            eventType == DecodeEventType.CALL_UNIT_TO_UNIT_ENCRYPTED ||
            eventType == DecodeEventType.CALL_INTERCONNECT ||
            eventType == DecodeEventType.CALL_INTERCONNECT_ENCRYPTED)
        {
            return false;
        }

        if(eventType != null)
        {
            if(eventType.name().contains("GROUP"))
            {
                return true;
            }

            if(eventType.isVoiceCallEvent() &&
                (Protocol.TALKGROUP_PROTOCOLS.contains(event.getProtocol()) ||
                 event.getProtocol() == Protocol.APCO25_PHASE2))
            {
                return true;
            }
        }

        return false;
    }
}
