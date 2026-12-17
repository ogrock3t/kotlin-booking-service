ALTER TABLE booking_requests
    DROP CONSTRAINT booking_requests_status_check,
    DROP CONSTRAINT booking_requests_check1,
    ALTER COLUMN status TYPE VARCHAR(9),
    ADD COLUMN cancellation_reason VARCHAR(500),
    ADD CONSTRAINT booking_requests_status_check CHECK (status IN ('PENDING', 'APPROVED', 'CANCELLED')),
    ADD CONSTRAINT booking_requests_approval_check CHECK (
        (status IN ('PENDING', 'CANCELLED') AND booking_id IS NULL AND approved_by IS NULL AND approved_at IS NULL)
        OR (status IN ('APPROVED', 'CANCELLED') AND booking_id IS NOT NULL AND approved_by IS NOT NULL AND approved_at IS NOT NULL)
    ),
    ADD CONSTRAINT booking_requests_reason_check CHECK (status = 'CANCELLED' OR cancellation_reason IS NULL);

UPDATE booking_requests request
SET status = 'CANCELLED'
WHERE request.status = 'APPROVED'
    AND NOT EXISTS (SELECT 1 FROM bookings WHERE id = request.booking_id);
