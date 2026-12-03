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

