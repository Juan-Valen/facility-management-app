CREATE USER appuser WITH PASSWORD '4Ter-Vw*39';
CREATE DATABASE facility_management;
GRANT ALL PRIVILEGES ON DATABASE facility_management TO appuser;

\c facility_management;

/*  TABLES   */
CREATE TABLE users
(
    user_id SERIAL NOT NULL,
    email VARCHAR(400) NOT NULL,
    name VARCHAR(250) NOT NULL,
    PRIMARY KEY (user_id),
    UNIQUE (email)
);

CREATE TABLE clients
(
  client_id SERIAL NOT NULL,
  name TEXT NOT NULL,
  y_tunnus CHAR(8) NOT NULL,
  status BOOLEAN NOT NULL,
  PRIMARY KEY (client_id)
);

CREATE TABLE areas
(
  area_id SERIAL NOT NULL,
  client_id INT NULL,
  supervisor_id INT NULL,
  name VARCHAR(250) NOT NULL,
  address_street VARCHAR(250) NULL,
  address_code VARCHAR(7) NULL,
  addrees_city VARCHAR(50) NULL,
  code VARCHAR(30) NULL,
  PRIMARY KEY (area_id),
  FOREIGN KEY (client_id) REFERENCES clients(client_id),
  FOREIGN KEY (supervisor_id) REFERENCES users(user_id)
);

CREATE TABLE suppliers
(
    supplier_id SERIAL NOT NULL,
    name VARCHAR(300) NOT NULL,
    y_tunnus VARCHAR(8) NULL,
    PRIMARY KEY (supplier_id)
);


CREATE TABLE products
(
    product_id SERIAL NOT NULL,
    barcode CHAR(13) NULL,
    supplier_id INT NULL,
    name VARCHAR(50) NOT NULL,
    details VARCHAR(250) NULL,
    type VARCHAR(50) NULL,   /* tools, equipment, consumables, fixtures */
    unit VARCHAR(20) NULL,
    price NUMERIC NULL,
    PRIMARY KEY (product_id)
);

CREATE TABLE labels
(
    label_id SERIAL NOT NULL PRIMARY KEY,
    parent_label_id INT NULL,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(400) NULL
);

CREATE TABLE products_labels
(
    product_id INT NOT NULL,
    label_id INT NOT NULL,
    PRIMARY KEY (product_id, label_id),
    FOREIGN KEY (product_id) REFERENCES products(product_id),
    FOREIGN KEY (label_id) REFERENCES labels(label_id)
);

CREATE TABLE areas_supplies
(
    area_id INT NOT NULL,
    product_id INT NOT NULL,
    invoice BIT NOT NULL,
    quantity INT NULL,
    min INT NULL,
    max INT NULL,
    PRIMARY KEY(area_id, product_id),
    FOREIGN KEY (area_id) REFERENCES areas(area_id),
    FOREIGN KEY (product_id) REFERENCES products(product_id)
);

CREATE TABLE spots
(
    spot INT2 NOT NULL,
    area_id INT NULL,
    details VARCHAR(200) NULL,
    PRIMARY KEY (spot)
);

CREATE TABLE sets
(
    set_id SERIAL NOT NULL,
    spot INT2 NULL,
    set INT2 NULL,
    name VARCHAR(50) NULL,
    rfid varchar(50) NULL,
    PRIMARY KEY (set_id),
    FOREIGN KEY (spot) REFERENCES spots(spot)
);

CREATE TABLE keys
(
    key_id SERIAL NOT NULL,
    set_id INT NOT NULL,
    type VARCHAR NOT NULL,
    details VARCHAR(250) NULL,
    PRIMARY KEY (key_id),
    FOREIGN KEY (set_id) REFERENCES sets(set_id)
);


/*  GRANT PRIVILEGES   */

GRANT ALL PRIVILEGES ON ALL TABLES IN SCHEMA public TO appuser;
GRANT ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public TO appuser;

/*  INSERT TEST DATA   */
/*USERS*/
INSERT INTO users(email, name)
VALUES
    ('john.doe@example.com', 'John Doe'),
    ('jane.smith@example.com', 'Jane Smith'),
    ('bob.johnson@example.com', 'Bob Johnson'),
    ('alice.williams@example.com', 'Alice Williams'),
    ('mikebrown@example.com', 'Mike Brown'),
    ('sarah.taylor@example.com', 'Sarah Taylor'),
    ('kevinwhite@example.com', 'Kevin White'),
    ('emilykim@example.com', 'Emily Kim'),
    ('davidlee@example.com', 'David Lee'),
    ('lisa.patel@example.com', 'Lisa Patel');

/*AREAS*/
INSERT INTO clients(name, y_tunnus, status)
VALUES
        ('Metropolia Oy', '123456-7', TRUE),
        ('Nissan Oy', '765432-1', TRUE),
        ('Toyota Oy', '654321-7', TRUE),
        ('Kone Oy', '543217-6',  TRUE),
        ('Unity Oy', '432176-5', TRUE);

INSERT INTO areas(client_id, supervisor_id, name, address_street, address_code, addrees_city)
VALUES
    (1, 1, 'Helsinki Central Office - Normal', 'Mannerheimintie 1', '00100', 'Helsinki'),
    (2, 1, 'Helsinki University - Deep', 'Yrjönkatu 9', '00170', 'Helsinki'),
    (3, 1, 'Helsinki Market Hall - Surfaces', 'Eerikinkatu 2', '00170', 'Helsinki'),
    (4, 1, 'Vaasa City Hall - Office Building', 'Siltakatu 4', '65100', 'Vaasa'),
    (5, 1, 'Oulu Shopping Center - Commercial Floor', 'Itämerenkatu 3', '90100', 'Oulu'),
    (2, 1, 'Hämeenlinna Residential Complex - Residential Building', 'Kaarinauksenkatu 12', '51100', 'Hämeenlinna'),
    (3, 1, 'Seinäjoki Downtown Area - Retail Store', 'Keskuskatu 8', '70100', 'Seinäjoki'),
    (5, 1, 'Vaasa Warehouse District - Warehouse', 'Rauhankatu 9', '33100', 'Vaasa'),
    (4, 1, 'Vaasa Research Facility - Laboratory', 'Teknikankatu 5', '33100', 'Vaasa'),
    (2, 1, 'Espoo Apartment Complex - Apartment Building', 'Mantelintie 6', '02320', 'Espoo'),
    (1, 1, 'Lohja Restaurant District - Restaurant', 'Mäkelänkatu 7', '05800', 'Lohja'),
    (2, 1, 'Lohja Hotel District - Hotel', 'Lahdentie 7', '05720', 'Lohja'),
    (3, 1, 'Lempäälä Public Library - Library', 'Pääkahvilankatu 2', '53100', 'Lempäälä'),
    (4, 1, 'Vaasa City Hall - City Hall', 'Pormestontie 18', '33100', 'Vaasa'),
    (5, 1, 'Vaasa Industrial Park - Industrial Building', 'Kalevantie 9', '65100', 'Vaasa'),
    (3, 1, 'Seinäjoki Church District - Church', 'Kirkkokatu 7', '70100', 'Seinäjoki'),
    (1, 1, 'Oulu Highway Maintenance - Highway', 'Maantie 4', '90100', 'Oulu'),
    (3, 1, 'Vaasa Roadside Services - Roadside Service', 'Helsingintie 3', '33100', 'Vaasa'),
    (1, 1, 'Hämeenlinna Train Station - Train Station', 'Rautatienkatu 9', '51100', 'Hämeenlinna'),
    (2, 1, 'Seinäjoki Factory District - Factory Building', 'Teollisuuskatu 10', '70100', 'Seinäjoki');

/*KEYS*/
INSERT INTO spots(spot, area_id, details)
VALUES
    (1, 1, 'Office Building, Common areas, reception, security desk'),
    (2, 2, 'University, Dormitory rooms, common areas, laundry facilities'),
    (3, 3, 'Train Station, Train station platforms, ticketing area, waiting rooms'),
    (4, 4, 'City Hall, City hall council chambers, mayor''s office, public records'),
    (5, 5, 'Church, Nave, altar, sacristy, confessionals'),
    (6, 6, 'Castle, Great hall, throne room, armory, kitchen'),
    (7, 7, 'Church, Nave, altar, choir loft, organ'),
    (8, 8, 'Office Building, Office spaces, meeting rooms, break rooms'),
    (9, 9, 'Community Center, Walking trails, picnic areas, playground'),
    (10, 10, 'Cinema, Movie theaters, concession stands, snack bars'),
    (11, 11, 'Office Building, Office spaces, meeting rooms, break rooms, storage areas'),
    (12, 12, 'Small Office, Small office, meeting room, storage areas'),
    (13, 13, 'Theater, Stage, auditorium, dressing rooms, green room'),
    (14, 14, 'Art Gallery, Gallery, exhibit halls, conservation lab'),
    (15, 15, 'School, Classrooms, lecture halls, laboratories, library'),
    (16, 16, 'Recreation Center, Swimming pools, saunas, locker rooms'),
    (17, 17, 'Office Building, Office spaces, meeting rooms, break rooms, storage areas'),
    (18, 18, 'Office Building, Office spaces, meeting rooms, break rooms, rooftop garden'),
    (19, 19, 'School, Classrooms, lecture halls, laboratories, library'),
    (20, 20, 'Office Building, Office spaces, meeting rooms, break rooms, storage areas'),
    (21, 1, 'Train Station, Platforms, concourse, station master''s office'),
    (22, 2, 'University, Library, study areas, computer labs'),
    (23, 3, 'City Hall, Public square, monuments, fountains'),
    (24, 4, 'Market, Stalls, vendors, food court'),
    (25, 5, 'Historic District, Historic homes, museums, galleries'),
    (26, 6, 'Castle, Castle walls, towers, courtyards'),
    (27, 7, 'Art Gallery, Gallery, exhibit halls, conservation lab'),
    (28, 8, 'Office Building, Office spaces, meeting rooms, break rooms, waterfront views'),
    (29, 9, 'Art Museum, Public art installation, interactive exhibits'),
    (30, 10, 'Cinema, Theaters, concession stands, snack bars, VIP lounge');

INSERT INTO sets(spot, set, name, rfid)
VALUES
    (1, 1, NULL, '1234'),
    (1, 2, 'Management', '5678'),
    (1, 3, 'HR Department', '9012'),
    (2, 1, NULL, '1111'),
    (2, 2, 'Faculty', '2222'),
    (2, 3, 'Staff', '3333'),
    (3, 1, NULL, '4444'),
    (3, 2, 'Train Station Staff', '5555'),
    (3, 3, 'Concourse Employees', '6666'),
    (4, 1, NULL, '7777'),
    (4, 2, 'City Hall Council', '8888'),
    (4, 3, 'Public Records Office', '9999'),
    (5, 1, NULL, 'AAAA'),
    (5, 2, 'Church Members', 'BBBB'),
    (5, 3, 'Sacristy', 'CCCC'),
    (6, 1, NULL, 'DDDD'),
    (6, 2, 'Castle Guards', 'EEEEE'),
    (6, 3, 'Towers', 'FFFFF'),
    (7, 1, NULL, 'GGGG'),
    (7, 2, 'Art Gallery Visitors', 'HHHHH'),
    (7, 3, 'Gallery Staff', 'IIIII'),
    (8, 1, NULL, 'JJJJJ'),
    (8, 2, 'Office Building Tenants', 'KKKKK'),
    (8, 3, 'Break Room', 'LLLLL'),
    (9, 1, NULL, 'MMMMM'),
    (9, 2, 'Community Center Staff', 'NNNNN'),
    (9, 3, 'Playground', 'OOOOO'),
    (10, 1, NULL, 'PPPPP'),
    (10, 2, 'Cinema Employees', 'QQQQQ'),
    (10, 3, 'VIP Lounge', 'RRRRR'),
    (11, 1, NULL, 'SSSSS'),
    (11, 2, 'Theater Performers', 'TTTTT'),
    (11, 3, 'Green Room', 'UUUUU');


INSERT INTO keys(set_id, type, details)
VALUES
    (1, 1, '123456789012'),
    (1, 2, '5678'),
    (1, 3, 'blue square key'),
    (2, 1, '111111111112'),
    (2, 2, '2222'),
    (2, 3, 'black and blue circle key'),
    (3, 1, '444444444446'),
    (3, 2, '5555'),
    (3, 3, 'digital locking system'),
    (4, 1, '777777777778'),
    (4, 2, '8888'),
    (4, 3, 'blue square key'),
    (5, 1, 'AAAAAAAAAAAAA'),
    (5, 2, 'BBBB'),
    (5, 3, 'black and blue circle key'),
    (6, 1, 'DDDDDDDDDDDDD'),
    (6, 2, 'EEEEE'),
    (6, 3, 'digital locking system'),
    (7, 1, 'GGGGGGGGGGGGG'),
    (7, 2, 'HHHHH'),
    (7, 3, 'blue square key'),
    (8, 1, 'JJJJJJJJJJJJJ'),
    (8, 2, 'KKKKK'),
    (8, 3, 'black and blue circle key'),
    (9, 1, 'MMMMMMMMMMMM'),
    (9, 2, 'NNNNN'),
    (9, 3, 'blue square key'),
    (10, 1, 'PPPPPPPPPPPP'),
    (10, 2, 'QQQQQ'),
    (10, 3, 'black and blue circle key'),
    (11, 1, 'SSSSSSSSSSSS'),
    (11, 2, 'TTTTT'),
    (11, 3, 'blue square key'),
    (12, 1, 'VVVVVVVVVVVV'),
    (12, 2, 'WWWWWW'),
    (12, 3, 'black and blue circle key');



-- >>> WECLEAN APP ADDITIONS
/* ======================================================================
   WeClean app additions (Tanvir) — every DB change is listed in
   backlog/DATABASE_CHANGES.md. Only ADDs tables/columns; Juan's tables
   above are unchanged. Safe to run again (IF NOT EXISTS / WHERE NOT EXISTS),
   so an existing database can be updated with:
     sed -n '/^-- >>> WECLEAN APP ADDITIONS/,$p' database/init.sql | psql -d facility_management
   ====================================================================== */

/* -- Part 0: server for the app -- */
ALTER TABLE users ADD COLUMN IF NOT EXISTS role VARCHAR(20) NOT NULL DEFAULT 'Worker';
DO $$ BEGIN
    ALTER TABLE users ADD CONSTRAINT users_role_check CHECK (role IN ('Manager', 'Supervisor', 'Worker'));
EXCEPTION WHEN duplicate_object THEN NULL; END $$;
ALTER TABLE users ADD COLUMN IF NOT EXISTS entra_oid UUID NULL UNIQUE;  -- "oid" claim of the sign-in token

-- Central (warehouse) stock that the Supplies screen shows and orders draw from.
-- areas_supplies.quantity stays the on-site stock per area.
ALTER TABLE products ADD COLUMN IF NOT EXISTS stock INT NULL CHECK (stock >= 0);

/* -- Seed data so the app has something to show (skipped if it already exists) -- */
UPDATE users SET role = 'Manager'    WHERE email = 'john.doe@example.com';
UPDATE users SET role = 'Supervisor' WHERE email = 'jane.smith@example.com';

INSERT INTO suppliers (name, y_tunnus)
SELECT v.name, v.y FROM (VALUES ('Kiilto Clean Oy', '201234-5'), ('Berner Oy', '109876-1')) AS v(name, y)
WHERE NOT EXISTS (SELECT 1 FROM suppliers s WHERE s.name = v.name);

-- EAN-13 barcodes with valid check digits.
INSERT INTO products (barcode, supplier_id, name, details, type, unit, price, stock)
SELECT v.barcode, (SELECT supplier_id FROM suppliers WHERE name = v.supplier), v.name, v.details, v.type, v.unit, v.price, v.stock
FROM (VALUES
    ('6430012345679', 'Kiilto Clean Oy', 'ViroGuard Broad-Spectrum Disinfectant', 'Ready-to-use virucidal spray. Contact time 60 s.', 'consumables', '1 L spray', 12.90, 18),
    ('6430012345686', 'Kiilto Clean Oy', 'ViroGuard Surface Disinfectant', 'Surface disinfectant for non-porous surfaces.', 'consumables', '1 L trigger spray', 11.50, 24),
    ('6430098765439', 'Kiilto Clean Oy', 'OxyBright Enzyme Deep Cleaner', 'Dilute 1:64 for daily use, 1:32 for heavy soil.', 'consumables', '5 gal', 64.00, 4),
    ('6430011112227', 'Berner Oy', 'NitriSafe Nitrile Gloves (M)', 'EN 455 certified. Single use.', 'consumables', 'box of 100', 8.90, 120),
    ('6430033334447', 'Berner Oy', 'CrystalView Glass Cleaner', 'Spray and wipe with a microfiber cloth.', 'consumables', '750 ml', 4.20, 45),
    ('6430055556667', 'Berner Oy', 'FlexiMop Microfiber Mop Head', 'Machine washable up to 95 °C.', 'tools', '40 cm pad', 9.80, 0),
    ('6430077778887', 'Berner Oy', 'HeavyDuty Waste Bags 125L', 'Tear-resistant, 40 µm.', 'consumables', 'roll of 25', 6.40, 9),
    ('6430099990007', 'Kiilto Clean Oy', 'PureHands Alcohol Sanitizer', '70 % ethanol hand rub gel.', 'consumables', '500 ml pump', 5.60, 40),
    ('6430044445552', 'Kiilto Clean Oy', 'BowlFresh Toilet Cleaner', 'Thick acidic gel for limescale.', 'consumables', '750 ml', 3.90, 30),
    ('6430066667772', 'Kiilto Clean Oy', 'GlossGuard Floor Polish', 'Self-shining polish for vinyl floors.', 'consumables', '5 L', 39.00, 6),
    ('6430088889992', 'Berner Oy', 'SoftDry Paper Towels', 'Two-ply, 150 sheets per roll.', 'consumables', 'pack of 12', 14.50, 60),
    ('6430022223332', 'Berner Oy', 'CitroForce Degreaser', 'Kitchen degreaser for hoods and grills.', 'consumables', '1 L', 7.80, 2)
) AS v(barcode, supplier, name, details, type, unit, price, stock)
WHERE NOT EXISTS (SELECT 1 FROM products p WHERE TRIM(p.barcode) = v.barcode);

-- Rows that existed before the stock column: start from the on-site quantities.
UPDATE products p SET stock = COALESCE((SELECT SUM(s.quantity) FROM areas_supplies s WHERE s.product_id = p.product_id), 0)
WHERE p.stock IS NULL;

INSERT INTO areas_supplies (area_id, product_id, invoice, quantity, min, max)
SELECT v.area_id, p.product_id, B'0', v.quantity, v.min, v.max
FROM (VALUES
    (1, '6430012345679', 10, 5, 20), (2, '6430012345679', 8, 5, 20), (3, '6430012345686', 18, 5, 30),
    (2, '6430098765439', 6, 10, 30), (1, '6430011112227', 60, 20, 150), (4, '6430011112227', 60, 20, 150),
    (5, '6430033334447', 45, 10, 60), (6, '6430077778887', 9, 10, 40), (7, '6430099990007', 40, 10, 60),
    (1, '6430044445552', 3, 5, 15), (3, '6430022223332', 2, 4, 12), (11, '6430022223332', 1, 4, 12)
) AS v(area_id, barcode, quantity, min, max)
JOIN products p ON TRIM(p.barcode) = v.barcode
WHERE EXISTS (SELECT 1 FROM areas a WHERE a.area_id = v.area_id)
ON CONFLICT (area_id, product_id) DO NOTHING;

/* -- Part 1: NFC key rings --
   The NTAG215 sticker is on the key ring, which is a row of `sets` (the keys in `keys` hang on it),
   so the UID goes on sets. Uppercase hex without separators, e.g. 04A23B1C5D6E80. */
ALTER TABLE sets ADD COLUMN IF NOT EXISTS nfc_uid VARCHAR(32) NULL UNIQUE;
UPDATE sets SET nfc_uid = '04A23B1C5D6E80' WHERE spot = 1 AND set = 1 AND nfc_uid IS NULL
    AND NOT EXISTS (SELECT 1 FROM sets WHERE nfc_uid = '04A23B1C5D6E80');
UPDATE sets SET nfc_uid = '04B7C2D91A3F80' WHERE spot = 1 AND set = 2 AND nfc_uid IS NULL
    AND NOT EXISTS (SELECT 1 FROM sets WHERE nfc_uid = '04B7C2D91A3F80');

/* -- Part 2: chat (backlog/CHAT_DATABASE.md) -- */
CREATE TABLE IF NOT EXISTS conversations
(
    conversation_id SERIAL NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (conversation_id)
);

-- Two rows per 1:1 chat. A group chat later = more rows, no schema change.
CREATE TABLE IF NOT EXISTS conversation_members
(
    conversation_id INT NOT NULL,
    user_id INT NOT NULL,
    last_read_at TIMESTAMPTZ NULL,
    PRIMARY KEY (conversation_id, user_id),
    FOREIGN KEY (conversation_id) REFERENCES conversations(conversation_id),
    FOREIGN KEY (user_id) REFERENCES users(user_id)
);
CREATE INDEX IF NOT EXISTS conversation_members_by_user ON conversation_members (user_id);

-- Chat photos, in the database to keep the setup simple (the app sends 200–500 KB JPEGs, max 5 MB).
CREATE TABLE IF NOT EXISTS chat_images
(
    image_id SERIAL NOT NULL,
    conversation_id INT NOT NULL,
    uploader_id INT NOT NULL,
    jpeg BYTEA NOT NULL CHECK (octet_length(jpeg) <= 5242880),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (image_id),
    FOREIGN KEY (conversation_id) REFERENCES conversations(conversation_id),
    FOREIGN KEY (uploader_id) REFERENCES users(user_id)
);

CREATE TABLE IF NOT EXISTS messages
(
    message_id SERIAL NOT NULL,
    conversation_id INT NOT NULL,
    sender_id INT NOT NULL,
    text VARCHAR(2000) NOT NULL,             -- '' when deleted
    client_id VARCHAR(64) NOT NULL,          -- sent by the app; stops duplicate messages on retry
    reply_to_id INT NULL,                    -- the message this one answers
    image_id INT NULL UNIQUE,                -- photo; then text is an optional caption
    status VARCHAR(10) NOT NULL DEFAULT 'Sent'
        CHECK (status IN ('Sent', 'Delivered', 'Read')),
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    sent_at TIMESTAMPTZ NOT NULL DEFAULT date_trunc('milliseconds', now()),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT date_trunc('milliseconds', now()),  -- create, status change, delete
    PRIMARY KEY (message_id),
    UNIQUE (conversation_id, sender_id, client_id),
    FOREIGN KEY (conversation_id) REFERENCES conversations(conversation_id),
    FOREIGN KEY (sender_id) REFERENCES users(user_id),
    FOREIGN KEY (reply_to_id) REFERENCES messages(message_id),
    FOREIGN KEY (image_id) REFERENCES chat_images(image_id)
);
CREATE INDEX IF NOT EXISTS messages_by_update ON messages (conversation_id, updated_at); -- polling: ?after=
CREATE INDEX IF NOT EXISTS messages_by_time   ON messages (conversation_id, sent_at);    -- paging:  ?before=

-- Seed: one conversation between John (Manager) and Bob (Worker), only on an empty chat.
DO $$
DECLARE c INT;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM conversations)
       AND EXISTS (SELECT 1 FROM users WHERE email = 'john.doe@example.com')
       AND EXISTS (SELECT 1 FROM users WHERE email = 'bob.johnson@example.com') THEN
        INSERT INTO conversations DEFAULT VALUES RETURNING conversation_id INTO c;
        INSERT INTO conversation_members (conversation_id, user_id)
        SELECT c, user_id FROM users WHERE email IN ('john.doe@example.com', 'bob.johnson@example.com');
        INSERT INTO messages (conversation_id, sender_id, text, client_id, sent_at, updated_at)
        SELECT c, user_id, 'Hi Bob, is the Market Hall done?', 'seed-1', date_trunc('milliseconds', now()) - interval '2 hours', date_trunc('milliseconds', now()) - interval '2 hours'
        FROM users WHERE email = 'john.doe@example.com';
        INSERT INTO messages (conversation_id, sender_id, text, client_id, sent_at, updated_at)
        SELECT c, user_id, 'Yes, finished at 14:30.', 'seed-2', date_trunc('milliseconds', now()) - interval '1 hour', date_trunc('milliseconds', now()) - interval '1 hour'
        FROM users WHERE email = 'bob.johnson@example.com';
    END IF;
END $$;

/* -- Part 4: data the app had only on the device -- */
CREATE TABLE IF NOT EXISTS shifts
(
    shift_id SERIAL NOT NULL,
    shift_date DATE NOT NULL,
    title VARCHAR(100) NOT NULL,
    user_id INT NOT NULL,                       -- who works the shift
    type VARCHAR(20) NOT NULL DEFAULT 'Normal' CHECK (type IN ('Normal', 'Training', 'Hazardous')),
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    area_id INT NULL,
    location VARCHAR(250) NULL,                 -- free text when there is no area
    notes VARCHAR(1000) NOT NULL DEFAULT '',
    created_by INT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (shift_id),
    FOREIGN KEY (user_id) REFERENCES users(user_id),
    FOREIGN KEY (area_id) REFERENCES areas(area_id),
    FOREIGN KEY (created_by) REFERENCES users(user_id)
);
CREATE INDEX IF NOT EXISTS shifts_by_date ON shifts (shift_date);

-- Server-side cart per user (API #7–#11).
CREATE TABLE IF NOT EXISTS cart_items
(
    user_id INT NOT NULL,
    product_id INT NOT NULL,
    quantity INT NOT NULL CHECK (quantity > 0),
    added_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (user_id, product_id),
    FOREIGN KEY (user_id) REFERENCES users(user_id),
    FOREIGN KEY (product_id) REFERENCES products(product_id)
);

CREATE TABLE IF NOT EXISTS orders
(
    order_id SERIAL NOT NULL,
    user_id INT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PLACED',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (order_id),
    FOREIGN KEY (user_id) REFERENCES users(user_id)
);
CREATE INDEX IF NOT EXISTS orders_by_user ON orders (user_id, created_at);

CREATE TABLE IF NOT EXISTS order_items
(
    order_id INT NOT NULL,
    product_id INT NOT NULL,
    quantity INT NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (order_id, product_id),
    FOREIGN KEY (order_id) REFERENCES orders(order_id),
    FOREIGN KEY (product_id) REFERENCES products(product_id)
);

-- "Log custodial audit" on an area (API #16); the newest one is the area's "last cleaned".
CREATE TABLE IF NOT EXISTS audits
(
    audit_id SERIAL NOT NULL,
    area_id INT NOT NULL,
    user_id INT NOT NULL,
    note VARCHAR(500) NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (audit_id),
    FOREIGN KEY (area_id) REFERENCES areas(area_id),
    FOREIGN KEY (user_id) REFERENCES users(user_id)
);
CREATE INDEX IF NOT EXISTS audits_by_area ON audits (area_id, created_at);

-- Who took a key set and when it came back (API #19, #20). One open checkout per set.
CREATE TABLE IF NOT EXISTS key_checkouts
(
    checkout_id SERIAL NOT NULL,
    set_id INT NOT NULL,
    user_id INT NOT NULL,
    checked_out_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    returned_at TIMESTAMPTZ NULL,
    returned_by INT NULL,
    PRIMARY KEY (checkout_id),
    FOREIGN KEY (set_id) REFERENCES sets(set_id),
    FOREIGN KEY (user_id) REFERENCES users(user_id),
    FOREIGN KEY (returned_by) REFERENCES users(user_id)
);
CREATE UNIQUE INDEX IF NOT EXISTS key_checkouts_one_open ON key_checkouts (set_id) WHERE returned_at IS NULL;
CREATE INDEX IF NOT EXISTS key_checkouts_by_set ON key_checkouts (set_id, checked_out_at);

-- Seed: two weeks of shifts around today (only when the table is empty).
INSERT INTO shifts (shift_date, title, user_id, type, start_time, end_time, area_id, notes)
SELECT d::date, v.title, u.user_id, v.type, v.start_t::time, v.end_t::time, v.area_id, v.notes
FROM generate_series(current_date - 3, current_date + 10, interval '1 day') AS d
CROSS JOIN (VALUES
    ('Sanitization', 'bob.johnson@example.com', 'Normal', '07:00', '15:00', 1, 'Standard surface sanitization.'),
    ('Deep clean', 'alice.williams@example.com', 'Hazardous', '16:00', '22:00', 2, 'Use full PPE in the lab wing.'),
    ('New cleaner training', 'mikebrown@example.com', 'Training', '09:00', '13:00', 3, '')
) AS v(title, email, type, start_t, end_t, area_id, notes)
JOIN users u ON u.email = v.email
WHERE extract(isodow FROM d) < 6 AND NOT EXISTS (SELECT 1 FROM shifts)
  AND EXISTS (SELECT 1 FROM areas a WHERE a.area_id = v.area_id);

/* -- Part 5: roles -- */
-- users.role already exists (part 0). Orders by cleaners wait for a manager: who decided and when.
ALTER TABLE orders ADD COLUMN IF NOT EXISTS decided_by INT NULL REFERENCES users(user_id);
ALTER TABLE orders ADD COLUMN IF NOT EXISTS decided_at TIMESTAMPTZ NULL;
DO $$ BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'orders_status_check') THEN
        UPDATE orders SET status = 'APPROVED' WHERE status = 'PLACED';
        ALTER TABLE orders ADD CONSTRAINT orders_status_check CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED'));
    END IF;
END $$;
ALTER TABLE orders ALTER COLUMN status SET DEFAULT 'PENDING';
CREATE INDEX IF NOT EXISTS orders_pending ON orders (created_at) WHERE status = 'PENDING';

/* -- Part 6: task checklists per area -- */
-- The checklist template of an area (managers edit it). Removing a task sets active = FALSE so old runs keep their task.
CREATE TABLE IF NOT EXISTS area_tasks
(
    task_id SERIAL NOT NULL,
    area_id INT NOT NULL,
    title VARCHAR(200) NOT NULL,
    position INT NOT NULL DEFAULT 0,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (task_id),
    FOREIGN KEY (area_id) REFERENCES areas(area_id)
);
CREATE INDEX IF NOT EXISTS area_tasks_by_area ON area_tasks (area_id, position) WHERE active;

-- Photo proof for a done task (JPEG, max 5 MB like chat photos).
CREATE TABLE IF NOT EXISTS task_photos
(
    photo_id SERIAL NOT NULL,
    uploaded_by INT NOT NULL,
    data BYTEA NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (photo_id),
    FOREIGN KEY (uploaded_by) REFERENCES users(user_id)
);

-- A task done on a day (one row per task per day; the shift is filled in when one matches).
CREATE TABLE IF NOT EXISTS task_runs
(
    run_id SERIAL NOT NULL,
    task_id INT NOT NULL,
    run_date DATE NOT NULL,
    shift_id INT NULL,
    done_by INT NOT NULL,
    done_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    photo_id INT NULL,
    note VARCHAR(500) NULL,
    PRIMARY KEY (run_id),
    UNIQUE (task_id, run_date),
    FOREIGN KEY (task_id) REFERENCES area_tasks(task_id),
    FOREIGN KEY (shift_id) REFERENCES shifts(shift_id) ON DELETE SET NULL,
    FOREIGN KEY (done_by) REFERENCES users(user_id),
    FOREIGN KEY (photo_id) REFERENCES task_photos(photo_id)
);
CREATE INDEX IF NOT EXISTS task_runs_by_date ON task_runs (run_date);

-- Seed: a standard checklist for every area that has none.
INSERT INTO area_tasks (area_id, title, position)
SELECT a.area_id, t.title, t.position
FROM areas a
CROSS JOIN (VALUES (1, 'Empty bins and replace liners'), (2, 'Wipe and disinfect touch surfaces'),
                   (3, 'Vacuum or mop floors'), (4, 'Restock paper, soap and sanitizer'),
                   (5, 'Store chemicals safely and lock the cupboard')) AS t(position, title)
WHERE NOT EXISTS (SELECT 1 FROM area_tasks x WHERE x.area_id = a.area_id);

/* -- Part 7: notifications -- */
-- Push tokens (FCM on Android; APNs later). A token belongs to one user; signing in elsewhere moves it.
CREATE TABLE IF NOT EXISTS device_tokens
(
    token VARCHAR(4096) NOT NULL,
    user_id INT NOT NULL,
    platform VARCHAR(10) NOT NULL CHECK (platform IN ('android', 'ios')),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (token),
    FOREIGN KEY (user_id) REFERENCES users(user_id)
);
CREATE INDEX IF NOT EXISTS device_tokens_by_user ON device_tokens (user_id);

-- Every notification is also kept here: the app polls it and shows local notifications
-- (iOS has no push without the paid Apple account; Android works without Firebase too).
CREATE TABLE IF NOT EXISTS notifications
(
    notification_id BIGSERIAL NOT NULL,
    user_id INT NOT NULL,
    kind VARCHAR(30) NOT NULL,
    title VARCHAR(200) NOT NULL,
    body VARCHAR(1000) NOT NULL DEFAULT '',
    data JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    read_at TIMESTAMPTZ NULL,
    PRIMARY KEY (notification_id),
    FOREIGN KEY (user_id) REFERENCES users(user_id)
);
CREATE INDEX IF NOT EXISTS notifications_by_user ON notifications (user_id, notification_id);

-- Sent-once markers for the reminder jobs.
ALTER TABLE shifts ADD COLUMN IF NOT EXISTS reminded_at TIMESTAMPTZ NULL;
ALTER TABLE key_checkouts ADD COLUMN IF NOT EXISTS overdue_notified_at TIMESTAMPTZ NULL;

/* -- Part 8: offline mode -- */
-- Writes queued offline are retried; the client's id (Idempotency-Key header) makes a retry return the
-- first result instead of ordering twice or checking a key out twice.
ALTER TABLE orders ADD COLUMN IF NOT EXISTS client_id VARCHAR(64) NULL;
CREATE UNIQUE INDEX IF NOT EXISTS orders_client_id ON orders (user_id, client_id) WHERE client_id IS NOT NULL;
ALTER TABLE key_checkouts ADD COLUMN IF NOT EXISTS client_id VARCHAR(64) NULL;
CREATE UNIQUE INDEX IF NOT EXISTS key_checkouts_client_id ON key_checkouts (user_id, client_id) WHERE client_id IS NOT NULL;

/* -- Part 9: stock alerts & reorder -- */
-- Below min_stock a product is "low stock" (badge, notification to managers, suggested order).
ALTER TABLE products ADD COLUMN IF NOT EXISTS min_stock INT NOT NULL DEFAULT 10;
DO $$ BEGIN
    ALTER TABLE products ADD CONSTRAINT products_min_stock_check CHECK (min_stock >= 0);
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

-- Deliveries a manager marked as received (they add stock); the dashboard compares them with usage.
CREATE TABLE IF NOT EXISTS restocks
(
    restock_id SERIAL PRIMARY KEY,
    user_id INT NOT NULL REFERENCES users (user_id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS restock_items
(
    restock_id INT NOT NULL REFERENCES restocks (restock_id) ON DELETE CASCADE,
    product_id INT NOT NULL REFERENCES products (product_id),
    quantity INT NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (restock_id, product_id)
);

/* -- Part 15: new Entra sign-ins wait for a manager -- */
-- 'Pending' = signed up but not approved: every /api route answers 403 until a manager sets a real role.
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_role_check;
ALTER TABLE users ADD CONSTRAINT users_role_check CHECK (role IN ('Manager', 'Supervisor', 'Worker', 'Pending'));

/* -- Part 16: managers assign checklist tasks to a person -- */
ALTER TABLE area_tasks ADD COLUMN IF NOT EXISTS assigned_to INT NULL REFERENCES users (user_id);

/* -- Part 17: team management -- */
-- 'Inactive' = deactivated (offboarding): no access, history kept. role_changes = audit log of every role change.
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_role_check;
ALTER TABLE users ADD CONSTRAINT users_role_check CHECK (role IN ('Manager', 'Supervisor', 'Worker', 'Pending', 'Inactive'));
CREATE TABLE IF NOT EXISTS role_changes
(
    change_id SERIAL PRIMARY KEY,
    user_id INT NOT NULL REFERENCES users (user_id),
    changed_by INT NULL REFERENCES users (user_id),
    old_role VARCHAR(20) NOT NULL,
    new_role VARCHAR(20) NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS role_changes_changed_at ON role_changes (changed_at DESC);

/* -- Part 18: alert when a shift ends with unticked checklist tasks -- */
ALTER TABLE shifts ADD COLUMN IF NOT EXISTS missed_checked_at TIMESTAMPTZ NULL;

/* -- Part 19: problem reports per area (photo from task_photos) -- */
CREATE TABLE IF NOT EXISTS issue_reports
(
    report_id SERIAL PRIMARY KEY,
    area_id INT NOT NULL REFERENCES areas (area_id),
    reported_by INT NOT NULL REFERENCES users (user_id),
    description VARCHAR(1000) NOT NULL,
    photo_id INT NULL REFERENCES task_photos (photo_id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolved_by INT NULL REFERENCES users (user_id),
    resolved_at TIMESTAMPTZ NULL
);
CREATE INDEX IF NOT EXISTS issue_reports_open ON issue_reports (area_id, created_at DESC) WHERE resolved_at IS NULL;

/* -- Part 20: clock in / out on shifts (planned vs actual hours) -- */
ALTER TABLE shifts ADD COLUMN IF NOT EXISTS clocked_in_at TIMESTAMPTZ NULL;
ALTER TABLE shifts ADD COLUMN IF NOT EXISTS clocked_out_at TIMESTAMPTZ NULL;

/* <<< END OF WECLEAN APP ADDITIONS (new parts are added above this line) */
GRANT ALL PRIVILEGES ON ALL TABLES IN SCHEMA public TO appuser;
GRANT ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public TO appuser;
