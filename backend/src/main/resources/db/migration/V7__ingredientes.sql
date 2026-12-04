-- Componentes (ingredientes, piezas…) de cada producto: si el negocio se queda sin uno, desde el
-- panel se marca como agotado y deja de poder pedirse TODO lo que lo lleva.
-- La carta de ejemplo usa nombres genéricos («Componente 1»…).

CREATE TABLE ingredientes (
    id         SERIAL PRIMARY KEY,
    nombre     VARCHAR(50) NOT NULL UNIQUE,
    disponible BOOLEAN     NOT NULL DEFAULT TRUE,
    orden      INT         NOT NULL DEFAULT 0
);

CREATE TABLE producto_ingredientes (
    producto_id    INT NOT NULL REFERENCES productos(id)    ON DELETE CASCADE,
    ingrediente_id INT NOT NULL REFERENCES ingredientes(id) ON DELETE CASCADE,
    PRIMARY KEY (producto_id, ingrediente_id)
);

CREATE INDEX idx_producto_ingredientes_ingrediente ON producto_ingredientes(ingrediente_id);

INSERT INTO ingredientes (nombre, orden) VALUES
    ('Componente 1', 1), ('Componente 2', 2), ('Componente 3', 3), ('Componente 4', 4), ('Componente 5', 5), ('Componente 6', 6),
    ('Componente 7', 7), ('Componente 8', 8), ('Componente 9', 9), ('Componente 10', 10), ('Componente 11', 11), ('Componente 12', 12),
    ('Componente 13', 13), ('Componente 14', 14), ('Componente 15', 15), ('Componente 16', 16), ('Componente 17', 17), ('Componente 18', 18),
    ('Componente 19', 19), ('Componente 20', 20), ('Componente 21', 21), ('Componente 22', 22), ('Componente 23', 23), ('Componente 24', 24),
    ('Componente 25', 25), ('Componente 26', 26), ('Componente 27', 27);

-- Enlaza un producto con una lista de ingredientes (por nombre)
CREATE TEMP TABLE _enlaces (producto_id INT, nombre TEXT);
INSERT INTO _enlaces (producto_id, nombre) VALUES
    (30, 'Componente 1'), (30, 'Componente 3'), (30, 'Componente 4'), (30, 'Componente 5'), (30, 'Componente 13'), (30, 'Componente 9'),
    (31, 'Componente 1'), (31, 'Componente 6'), (31, 'Componente 3'), (31, 'Componente 4'), (31, 'Componente 17'), (31, 'Componente 25'),
        (31, 'Componente 11'), (31, 'Componente 9'), (31, 'Componente 27'),
    (32, 'Componente 1'), (32, 'Componente 3'), (32, 'Componente 4'), (32, 'Componente 5'), (32, 'Componente 17'),
    (33, 'Componente 1'), (33, 'Componente 3'), (33, 'Componente 4'), (33, 'Componente 5'), (33, 'Componente 8'),
        (33, 'Componente 15'), (33, 'Componente 9'), (33, 'Componente 25'),
    (34, 'Componente 1'), (34, 'Componente 3'), (34, 'Componente 4'), (34, 'Componente 5'), (34, 'Componente 14'), (34, 'Componente 25'),
    (35, 'Componente 1'), (35, 'Componente 3'), (35, 'Componente 4'), (35, 'Componente 5'),
    (36, 'Componente 1'), (36, 'Componente 3'), (36, 'Componente 4'), (36, 'Componente 5'), (36, 'Componente 18'), (36, 'Componente 9'),
    (37, 'Componente 1'), (37, 'Componente 3'), (37, 'Componente 4'), (37, 'Componente 5'), (37, 'Componente 19'), (37, 'Componente 9'),
    (38, 'Componente 1'), (38, 'Componente 3'), (38, 'Componente 4'), (38, 'Componente 5'), (38, 'Componente 16'), (38, 'Componente 12'),
        (38, 'Componente 9'), (38, 'Componente 11'),
    (39, 'Componente 1'), (39, 'Componente 3'), (39, 'Componente 4'), (39, 'Componente 5'), (39, 'Componente 24'), (39, 'Componente 23'),
        (39, 'Componente 11'), (39, 'Componente 9'),
    (40, 'Componente 1'), (40, 'Componente 6'), (40, 'Componente 4'), (40, 'Componente 3'), (40, 'Componente 15'), (40, 'Componente 12'),
        (40, 'Componente 11'), (40, 'Componente 9'),
    (41, 'Componente 2'), (41, 'Componente 20'), (41, 'Componente 10'),
    (42, 'Componente 1'), (42, 'Componente 20'), (42, 'Componente 27'),
    (50, 'Componente 2'), (50, 'Componente 3'), (50, 'Componente 4'), (50, 'Componente 5'), (50, 'Componente 21'), (50, 'Componente 9'),
        (50, 'Componente 26'), (50, 'Componente 7'),
    (51, 'Componente 2'), (51, 'Componente 3'), (51, 'Componente 4'), (51, 'Componente 5'), (51, 'Componente 21'), (51, 'Componente 12'),
        (51, 'Componente 11'), (51, 'Componente 9'), (51, 'Componente 26'), (51, 'Componente 7'),
    (52, 'Componente 1'), (52, 'Componente 3'), (52, 'Componente 4'), (52, 'Componente 5'), (52, 'Componente 22'), (52, 'Componente 9'),
        (52, 'Componente 7'), (52, 'Componente 26');

INSERT INTO producto_ingredientes (producto_id, ingrediente_id)
SELECT e.producto_id, i.id FROM _enlaces e JOIN ingredientes i ON i.nombre = e.nombre;

DROP TABLE _enlaces;
