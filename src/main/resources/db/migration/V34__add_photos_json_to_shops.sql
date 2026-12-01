-- Add photos_json column to shops so shopkeeper uploaded showcase & cover photos sync to all customer devices
ALTER TABLE shops ADD COLUMN IF NOT EXISTS photos_json TEXT;
