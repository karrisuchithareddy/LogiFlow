package com.logiflow.service;

import com.logiflow.entity.Shipment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Calendar;
import java.util.TimeZone;

@Service
public class ShipmentPersistenceService {

    private static final String INSERT_SHIPMENT_SQL = """
        INSERT INTO shipments (
            partner_id,
            upload_job_id,
            shipment_id,
            origin,
            destination,
            weight,
            shipment_date,
            status,
            created_at,
            updated_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """;

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public ShipmentPersistenceService(JdbcTemplate jdbcTemplate, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    /**
     * Inserts a shipment row using JdbcTemplate within the caller's active Spring transaction.
     * Keeping this single-row INSERT outside Hibernate's persistence context prevents a
     * unique-constraint DataIntegrityViolationException from leaving a transient entity in the
     * Hibernate Session or marking the transaction rollback-only when caught as a duplicate.
     */
    public void insertShipment(Shipment shipment) {
        Instant now = Instant.now(clock);
        jdbcTemplate.update(INSERT_SHIPMENT_SQL, ps -> {
            Calendar utcCalendar = Calendar.getInstance(TimeZone.getTimeZone(ZoneOffset.UTC));
            Timestamp timestamp = Timestamp.from(now);
            ps.setLong(1, shipment.getPartner().getId());
            ps.setLong(2, shipment.getUploadJob().getId());
            ps.setString(3, shipment.getShipmentId());
            ps.setString(4, shipment.getOrigin());
            ps.setString(5, shipment.getDestination());
            ps.setBigDecimal(6, shipment.getWeight());
            ps.setDate(7, Date.valueOf(shipment.getShipmentDate()));
            ps.setString(8, shipment.getStatus().name());
            ps.setTimestamp(9, timestamp, utcCalendar);
            ps.setTimestamp(10, timestamp, utcCalendar);
        });
    }
}
