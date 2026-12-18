-- V2__add_cart_version.sql
-- Optimistic locking on the cart (GLOP-174).
-- Every change of the cart increments the version. A change based on an older version is refused,
-- so an article added while an order is being created is never deleted without being ordered.
ALTER TABLE cart ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;
