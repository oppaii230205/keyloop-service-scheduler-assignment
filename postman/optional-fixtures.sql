-- Optional Postman cases. Run only against a disposable, seeded development database.
-- This script inserts reference data and does not delete existing data.
BEGIN;
INSERT INTO customer (id, name) VALUES
  ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaa0001', 'Other demo customer') ON CONFLICT (id) DO NOTHING;
INSERT INTO qualification (id, name) VALUES
  ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaa0002', 'POSTMAN_SPECIALIST') ON CONFLICT (id) DO NOTHING;
INSERT INTO service_type (id, name, duration_minutes, required_qualification_id) VALUES
  ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaa0003', 'Specialist demo', 60, 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaa0002') ON CONFLICT (id) DO NOTHING;
INSERT INTO dealership (id, name) VALUES
  ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaa0004', 'No bay demo') ON CONFLICT (id) DO NOTHING;
INSERT INTO technician (id, dealership_id, name) VALUES
  ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaa0005', 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaa0004', 'Qualified demo technician') ON CONFLICT (id) DO NOTHING;
INSERT INTO technician_qualification (technician_id, qualification_id) VALUES
  ('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaa0005', '77777777-7777-4777-8777-777777777777') ON CONFLICT DO NOTHING;
COMMIT;
