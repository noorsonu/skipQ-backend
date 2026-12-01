-- Add services_json column to shops so shopkeeper rate card prices & durations sync to all customer devices
ALTER TABLE shops ADD COLUMN IF NOT EXISTS services_json TEXT;
