-- V7: Global reference data. Tenant-independent, safe to ship everywhere.
-- Idempotent: ON CONFLICT DO NOTHING so re-running changes nothing.

INSERT INTO sensor_definitions (code, display_name, unit, value_type, typical_min, typical_max) VALUES
    ('TEMPERATURE',     'Spindle Temperature',   '°C',   'CONTINUOUS',  15,   95),
    ('VIBRATION_RMS',   'Vibration (RMS)',       'mm/s', 'CONTINUOUS',   0,   15),
    ('SPINDLE_CURRENT', 'Spindle Current',       'A',    'CONTINUOUS',   0,   60),
    ('RPM',             'Spindle Speed',         'rpm',  'CONTINUOUS',   0, 12000),
    ('PRESSURE',        'Hydraulic Pressure',    'bar',  'CONTINUOUS',   0,  250),
    ('COOLANT_TEMP',    'Coolant Temperature',   '°C',   'CONTINUOUS',  10,   60),
    ('ACOUSTIC',        'Acoustic Emission',     'dB',   'CONTINUOUS',  40,  120)
ON CONFLICT (code) DO NOTHING;

INSERT INTO machine_types (organization_id, code, name, description) VALUES
    (NULL, 'CNC_MILL',    'CNC Milling Machine',  'Vertical or horizontal machining centre'),
    (NULL, 'CNC_LATHE',   'CNC Lathe',            'Turning centre'),
    (NULL, 'CNC_ROUTER',  'CNC Router',           'Router for softer materials'),
    (NULL, 'PUMP',        'Pump',                 'Centrifugal or positive displacement'),
    (NULL, 'COMPRESSOR',  'Air Compressor',       'Reciprocating or screw compressor'),
    (NULL, 'CONVEYOR',    'Conveyor',             'Belt or roller conveyor'),
    (NULL, 'PRESS',       'Hydraulic Press',      'Stamping or forming press')
ON CONFLICT DO NOTHING;

COMMENT ON TABLE sensor_definitions IS
    'Global sensor catalog. typical_min/max are sanity bounds for ingestion validation, not alarm thresholds. '
    'Alarm thresholds are per-machine, in machine_sensors.';
