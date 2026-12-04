CREATE TABLE IF NOT EXISTS categories (
    id SERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL UNIQUE,
    description TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS suppliers (
    id SERIAL PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    contact_email VARCHAR(120),
    phone VARCHAR(40),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Create the new shape for fresh databases. The ALTER statements below also
-- upgrade databases created by the earlier single-table application.
CREATE TABLE IF NOT EXISTS items (
    id SERIAL PRIMARY KEY,
    sku VARCHAR(50) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    category_id INTEGER REFERENCES categories(id) ON DELETE SET NULL,
    supplier_id INTEGER REFERENCES suppliers(id) ON DELETE SET NULL,
    quantity INTEGER NOT NULL DEFAULT 0 CHECK (quantity >= 0),
    reorder_level INTEGER NOT NULL DEFAULT 5 CHECK (reorder_level >= 0),
    price NUMERIC(10, 2) NOT NULL DEFAULT 0.00 CHECK (price >= 0),
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE items ADD COLUMN IF NOT EXISTS sku VARCHAR(50);
ALTER TABLE items ADD COLUMN IF NOT EXISTS category_id INTEGER REFERENCES categories(id) ON DELETE SET NULL;
ALTER TABLE items ADD COLUMN IF NOT EXISTS supplier_id INTEGER REFERENCES suppliers(id) ON DELETE SET NULL;
ALTER TABLE items ADD COLUMN IF NOT EXISTS reorder_level INTEGER NOT NULL DEFAULT 5 CHECK (reorder_level >= 0);
ALTER TABLE items ALTER COLUMN name TYPE VARCHAR(120);
UPDATE items SET sku = 'LEGACY-' || id::text WHERE sku IS NULL OR BTRIM(sku) = '';
ALTER TABLE items ALTER COLUMN sku SET NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS items_sku_unique_idx ON items(sku);

CREATE TABLE IF NOT EXISTS stock_movements (
    id SERIAL PRIMARY KEY,
    item_id INTEGER NOT NULL REFERENCES items(id) ON DELETE CASCADE,
    movement_type VARCHAR(10) NOT NULL CHECK (movement_type IN ('IN', 'OUT')),
    quantity_change INTEGER NOT NULL CHECK (quantity_change > 0),
    note VARCHAR(255),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS items_category_id_idx ON items(category_id);
CREATE INDEX IF NOT EXISTS items_supplier_id_idx ON items(supplier_id);
CREATE INDEX IF NOT EXISTS stock_movements_item_id_idx ON stock_movements(item_id);
CREATE INDEX IF NOT EXISTS stock_movements_created_at_idx ON stock_movements(created_at DESC);

INSERT INTO categories (name, description) VALUES
    ('General', 'Uncategorized inventory'),
    ('Electronics', 'Electronic equipment and accessories'),
    ('Office supplies', 'Everyday workplace supplies')
ON CONFLICT (name) DO NOTHING;

INSERT INTO suppliers (name, contact_email, phone)
SELECT 'Default supplier', NULL, NULL
WHERE NOT EXISTS (SELECT 1 FROM suppliers WHERE name = 'Default supplier')
ON CONFLICT DO NOTHING;
