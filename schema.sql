CREATE TABLE IF NOT EXISTS businesses (
    id SERIAL PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    slug VARCHAR(60) NOT NULL UNIQUE CHECK (slug ~ '^[a-z0-9]+([a-z0-9-]*[a-z0-9])?$'),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Existing single-tenant data is assigned to this tenant as the schema upgrades.
INSERT INTO businesses(name, slug) VALUES ('Default Business', 'default') ON CONFLICT (slug) DO NOTHING;

CREATE TABLE IF NOT EXISTS users (
    id SERIAL PRIMARY KEY,
    business_id INTEGER REFERENCES businesses(id) ON DELETE CASCADE,
    role VARCHAR(20) NOT NULL CHECK (role IN ('SITE_ADMIN', 'BUSINESS_ADMIN', 'CASHIER')),
    username VARCHAR(80) NOT NULL,
    login_identifier VARCHAR(150) NOT NULL UNIQUE,
    full_name VARCHAR(120) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by INTEGER REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CHECK ((role = 'SITE_ADMIN' AND business_id IS NULL) OR (role IN ('BUSINESS_ADMIN', 'CASHIER') AND business_id IS NOT NULL))
);

CREATE TABLE IF NOT EXISTS categories (
    id SERIAL PRIMARY KEY,
    business_id INTEGER NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
    name VARCHAR(100) NOT NULL,
    description TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT categories_business_name_key UNIQUE (business_id, name)
);
CREATE TABLE IF NOT EXISTS suppliers (
    id SERIAL PRIMARY KEY,
    business_id INTEGER NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
    name VARCHAR(120) NOT NULL,
    contact_email VARCHAR(120),
    phone VARCHAR(40),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS items (
    id SERIAL PRIMARY KEY,
    business_id INTEGER NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
    sku VARCHAR(50) NOT NULL,
    name VARCHAR(120) NOT NULL,
    category_id INTEGER REFERENCES categories(id) ON DELETE SET NULL,
    supplier_id INTEGER REFERENCES suppliers(id) ON DELETE SET NULL,
    quantity INTEGER NOT NULL DEFAULT 0 CHECK (quantity >= 0),
    reorder_level INTEGER NOT NULL DEFAULT 5 CHECK (reorder_level >= 0),
    price NUMERIC(10, 2) NOT NULL DEFAULT 0.00 CHECK (price >= 0),
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT items_business_sku_key UNIQUE (business_id, sku)
);
CREATE TABLE IF NOT EXISTS stock_movements (
    id SERIAL PRIMARY KEY,
    business_id INTEGER NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
    item_id INTEGER NOT NULL REFERENCES items(id) ON DELETE CASCADE,
    performed_by INTEGER REFERENCES users(id) ON DELETE SET NULL,
    movement_type VARCHAR(10) NOT NULL CHECK (movement_type IN ('IN', 'OUT')),
    quantity_change INTEGER NOT NULL CHECK (quantity_change > 0),
    note VARCHAR(255),
    payment_method VARCHAR(20) CHECK (payment_method IN ('CASH', 'CARD', 'MOBILE_MONEY', 'BANK_TRANSFER', 'OTHER') OR payment_method IS NULL),
    payment_reference VARCHAR(80),
    person_name VARCHAR(120),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS login_history (
    id SERIAL PRIMARY KEY,
    user_id INTEGER REFERENCES users(id) ON DELETE SET NULL,
    business_id INTEGER REFERENCES businesses(id) ON DELETE CASCADE,
    login_identifier VARCHAR(150) NOT NULL,
    success BOOLEAN NOT NULL,
    ip_address VARCHAR(64),
    user_agent TEXT,
    logged_in_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS activity_logs (
    id SERIAL PRIMARY KEY,
    business_id INTEGER REFERENCES businesses(id) ON DELETE CASCADE,
    user_id INTEGER REFERENCES users(id) ON DELETE SET NULL,
    action VARCHAR(80) NOT NULL,
    entity_type VARCHAR(50),
    entity_id INTEGER,
    details TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Upgrade earlier versions of the inventory tables without discarding data.
ALTER TABLE categories ADD COLUMN IF NOT EXISTS business_id INTEGER REFERENCES businesses(id) ON DELETE CASCADE;
ALTER TABLE suppliers ADD COLUMN IF NOT EXISTS business_id INTEGER REFERENCES businesses(id) ON DELETE CASCADE;
ALTER TABLE items ADD COLUMN IF NOT EXISTS business_id INTEGER REFERENCES businesses(id) ON DELETE CASCADE;
ALTER TABLE items ADD COLUMN IF NOT EXISTS sku VARCHAR(50);
ALTER TABLE stock_movements ADD COLUMN IF NOT EXISTS business_id INTEGER REFERENCES businesses(id) ON DELETE CASCADE;
ALTER TABLE stock_movements ADD COLUMN IF NOT EXISTS performed_by INTEGER REFERENCES users(id) ON DELETE SET NULL;
ALTER TABLE stock_movements ADD COLUMN IF NOT EXISTS payment_method VARCHAR(20);
ALTER TABLE stock_movements ADD COLUMN IF NOT EXISTS payment_reference VARCHAR(80);
ALTER TABLE stock_movements ADD COLUMN IF NOT EXISTS person_name VARCHAR(120);
UPDATE categories SET business_id = (SELECT id FROM businesses WHERE slug='default') WHERE business_id IS NULL;
UPDATE suppliers SET business_id = (SELECT id FROM businesses WHERE slug='default') WHERE business_id IS NULL;
UPDATE items SET business_id = (SELECT id FROM businesses WHERE slug='default') WHERE business_id IS NULL;
UPDATE items SET sku = 'LEGACY-' || id::text WHERE sku IS NULL OR BTRIM(sku)='';
UPDATE stock_movements m SET business_id = i.business_id FROM items i WHERE m.item_id=i.id AND m.business_id IS NULL;
ALTER TABLE categories ALTER COLUMN business_id SET NOT NULL;
ALTER TABLE suppliers ALTER COLUMN business_id SET NOT NULL;
ALTER TABLE items ALTER COLUMN business_id SET NOT NULL;
ALTER TABLE items ALTER COLUMN sku SET NOT NULL;
ALTER TABLE items ALTER COLUMN name TYPE VARCHAR(120);
ALTER TABLE stock_movements ALTER COLUMN business_id SET NOT NULL;

ALTER TABLE categories DROP CONSTRAINT IF EXISTS categories_name_key;
ALTER TABLE items DROP CONSTRAINT IF EXISTS items_sku_key;
DROP INDEX IF EXISTS items_sku_unique_idx;
DO $$ BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='categories_business_name_key') THEN
        ALTER TABLE categories ADD CONSTRAINT categories_business_name_key UNIQUE (business_id, name);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='items_business_sku_key') THEN
        ALTER TABLE items ADD CONSTRAINT items_business_sku_key UNIQUE (business_id, sku);
    END IF;
END $$;
DO $$ BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='stock_movements_payment_method_check') THEN
        ALTER TABLE stock_movements ADD CONSTRAINT stock_movements_payment_method_check
            CHECK (payment_method IN ('CASH','CARD','MOBILE_MONEY','BANK_TRANSFER','OTHER') OR payment_method IS NULL);
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS items_business_id_idx ON items(business_id);
CREATE INDEX IF NOT EXISTS items_category_id_idx ON items(category_id);
CREATE INDEX IF NOT EXISTS items_supplier_id_idx ON items(supplier_id);
CREATE INDEX IF NOT EXISTS categories_business_id_idx ON categories(business_id);
CREATE INDEX IF NOT EXISTS suppliers_business_id_idx ON suppliers(business_id);
CREATE INDEX IF NOT EXISTS stock_movements_business_id_idx ON stock_movements(business_id);
CREATE INDEX IF NOT EXISTS stock_movements_item_id_idx ON stock_movements(item_id);
CREATE INDEX IF NOT EXISTS stock_movements_created_at_idx ON stock_movements(created_at DESC);
CREATE INDEX IF NOT EXISTS users_business_id_idx ON users(business_id);
CREATE INDEX IF NOT EXISTS login_history_business_time_idx ON login_history(business_id, logged_in_at DESC);
CREATE INDEX IF NOT EXISTS activity_logs_business_time_idx ON activity_logs(business_id, created_at DESC);

INSERT INTO categories(business_id,name,description)
SELECT b.id, seed.name, seed.description FROM businesses b CROSS JOIN (VALUES
    ('General', 'Uncategorized inventory'),
    ('Electronics', 'Electronic equipment and accessories'),
    ('Office supplies', 'Everyday workplace supplies')
) AS seed(name,description) WHERE b.slug='default'
ON CONFLICT (business_id,name) DO NOTHING;
INSERT INTO suppliers(business_id,name,contact_email,phone)
SELECT id,'Default supplier',NULL,NULL FROM businesses b WHERE slug='default'
AND NOT EXISTS (SELECT 1 FROM suppliers s WHERE s.business_id=b.id AND s.name='Default supplier');
