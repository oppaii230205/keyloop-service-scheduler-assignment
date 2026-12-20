CREATE EXTENSION IF NOT EXISTS btree_gist;
CREATE TABLE customer (id uuid PRIMARY KEY, name text NOT NULL);
CREATE TABLE vehicle (id uuid PRIMARY KEY, customer_id uuid NOT NULL REFERENCES customer(id), vin text NOT NULL UNIQUE, UNIQUE(id, customer_id));
CREATE TABLE dealership (id uuid PRIMARY KEY, name text NOT NULL);
CREATE TABLE technician (id uuid PRIMARY KEY, dealership_id uuid NOT NULL REFERENCES dealership(id), name text NOT NULL, UNIQUE(id, dealership_id));
CREATE TABLE service_bay (id uuid PRIMARY KEY, dealership_id uuid NOT NULL REFERENCES dealership(id), name text NOT NULL, UNIQUE(id, dealership_id));
CREATE TABLE qualification (id uuid PRIMARY KEY, name text NOT NULL UNIQUE);
CREATE TABLE technician_qualification (technician_id uuid NOT NULL REFERENCES technician(id), qualification_id uuid NOT NULL REFERENCES qualification(id), PRIMARY KEY (technician_id, qualification_id));
CREATE TABLE service_type (id uuid PRIMARY KEY, name text NOT NULL, duration_minutes integer NOT NULL CHECK(duration_minutes > 0), required_qualification_id uuid NOT NULL REFERENCES qualification(id));
CREATE TABLE appointment (
 id uuid PRIMARY KEY, customer_id uuid NOT NULL, vehicle_id uuid NOT NULL, dealership_id uuid NOT NULL REFERENCES dealership(id),
 service_type_id uuid NOT NULL REFERENCES service_type(id), technician_id uuid NOT NULL, service_bay_id uuid NOT NULL,
 starts_at timestamptz NOT NULL, ends_at timestamptz NOT NULL, created_at timestamptz NOT NULL,
 CONSTRAINT valid_period CHECK(ends_at > starts_at),
 FOREIGN KEY (vehicle_id, customer_id) REFERENCES vehicle(id, customer_id),
 FOREIGN KEY (technician_id, dealership_id) REFERENCES technician(id, dealership_id),
 FOREIGN KEY (service_bay_id, dealership_id) REFERENCES service_bay(id, dealership_id),
 CONSTRAINT no_technician_overlap EXCLUDE USING gist (technician_id WITH =, tstzrange(starts_at, ends_at, '[)') WITH &&),
 CONSTRAINT no_bay_overlap EXCLUDE USING gist (service_bay_id WITH =, tstzrange(starts_at, ends_at, '[)') WITH &&)
);
CREATE TABLE idempotency_record (key uuid PRIMARY KEY, request_fingerprint text NOT NULL, appointment_id uuid REFERENCES appointment(id), response_status integer, response_body jsonb, created_at timestamptz NOT NULL);
