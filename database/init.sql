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
    type VARCHAR(50) NULL,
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

/*  PROCEDURES   */
CREATE PROCEDURE get_spots()
LANGUAGE plpgsql
AS $$
DECLARE
    -- Variable declarations (optional)
BEGIN
    -- Procedural code and SQL statements
    PERFORM * FROM spots;
END;
$$;

CREATE PROCEDURE add_spot(spot INT2, type VARCHAR(50), details VARCHAR(200) DEFAULT NULL)
LANGUAGE plpgsql
AS $$
DECLARE
    -- Variable declarations (optional)
BEGIN
    -- Procedural code and SQL statements
    INSERT INTO spots (type, spot, details)
    VALUES (type, spot, details);
END;
$$;

CREATE PROCEDURE update_spot(spot INT2, type VARCHAR(50), details VARCHAR(200) DEFAULT NULL)
LANGUAGE plpgsql
AS $$
DECLARE
    -- Variable declarations (optional)
BEGIN
    -- Procedural code and SQL statements
    UPDATE spots
    SET type = type, details = details
    WHERE spot = spot;
END;
$$;


CREATE PROCEDURE get_new_spots()
LANGUAGE plpgsql
AS $$
DECLARE
    -- Variable declarations (optional)
BEGIN
    -- Procedural code and SQL statements
    SELECT * FROM spots;
END;
$$;

/*  GRANT PRIVILEGES   */

GRANT ALL PRIVILEGES ON ALL TABLES IN SCHEMA public TO appuser;
GRANT ALL PRIVILEGES ON ALL SEQUENCES IN SCHEMA public TO appuser;

/*  INSERT TEST DATA   */
INSERT INTO users(email, name)
VALUES
        ('email@hotmail.com', 'name');

