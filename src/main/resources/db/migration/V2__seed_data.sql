-- Fictional seed data; omit explicit IDs so identity sequences stay in sync.
INSERT INTO doctors (name, specialty, consultation_fee, experience_years) VALUES
    ('Dr. Asha Nair', 'Cardiology', 1200.00, 12),
    ('Dr. Rohan Mehta', 'Cardiology', 1000.00, 8),
    ('Dr. Priya Kulkarni', 'Dermatology', 800.00, 6),
    ('Dr. Vikram Rao', 'Orthopedics', 1100.00, 10),
    ('Dr. Meera Joshi', 'Pediatrics', 700.00, 5);

INSERT INTO patients (name, phone, email) VALUES
    ('Ananya Verma', '+1-555-0101', 'ananya.verma@example.com'),
    ('Kabir Sharma', '+1-555-0102', 'kabir.sharma@example.com'),
    ('Neha Patel', '+1-555-0103', 'neha.patel@example.com');
