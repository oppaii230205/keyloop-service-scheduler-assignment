ALTER TABLE idempotency_record ALTER COLUMN response_body TYPE text USING response_body::text;
