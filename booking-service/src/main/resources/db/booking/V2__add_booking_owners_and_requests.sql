ALTER TABLE bookings ADD COLUMN user_id BIGINT CHECK (user_id > 0);
ALTER TABLE booking_history ADD COLUMN user_id BIGINT CHECK (user_id > 0);

CREATE TABLE booking_requests (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    room_id BIGINT NOT NULL CHECK (room_id > 0),
    user_id BIGINT NOT NULL CHECK (user_id > 0),
    title VARCHAR(200) NOT NULL CHECK (length(trim(title)) > 0),
    start_time TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    end_time TIMESTAMP(6) WITHOUT TIME ZONE NOT NULL,
    status VARCHAR(8) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED')),
    booking_id BIGINT UNIQUE,
    approved_by BIGINT CHECK (approved_by > 0),
    approved_at TIMESTAMP WITH TIME ZONE,
    CHECK (end_time > start_time),
    CHECK (
        (status = 'PENDING' AND booking_id IS NULL AND approved_by IS NULL AND approved_at IS NULL)
        OR (status = 'APPROVED' AND booking_id IS NOT NULL AND approved_by IS NOT NULL AND approved_at IS NOT NULL)
    )
);

CREATE INDEX idx_booking_requests_user_id ON booking_requests (user_id, id DESC);
