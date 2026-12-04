-- Franjas de mañana y de tarde: una sección puede venderse solo por la mañana o solo por la tarde
-- (horas en HORARIO_MANANA_* y HORARIO_TARDE_*, ver HorarioService). La franja de noche sigue
-- siendo la columna solo_noche, así que una sección no puede tener las dos.
ALTER TABLE categorias
    ADD COLUMN franja VARCHAR(10),
    ADD CONSTRAINT ck_categorias_franja CHECK (franja IN ('MANANA', 'TARDE')),
    ADD CONSTRAINT ck_categorias_una_franja CHECK (franja IS NULL OR NOT solo_noche);

-- Carta de ejemplo: una sección de mañana y otra de tarde, entre las secciones normales y la de noche

INSERT INTO categorias (id, nombre, orden, activa, franja, nota) VALUES
    (7, 'Productos de mañana', 5, TRUE, 'MANANA', 'Solo por la mañana.'),
    (8, 'Productos de tarde',  6, TRUE, 'TARDE',  'Solo por la tarde.');

INSERT INTO productos (id, categoria_id, nombre, descripcion, precio_unitario, disponible) VALUES
    (70, 7, 'Producto 70', 'Descripción de ejemplo.', 2.50, TRUE),
    (71, 7, 'Producto 71', 'Descripción de ejemplo.', 3.00, TRUE),
    (72, 7, 'Producto 72', 'Descripción de ejemplo.', 4.50, TRUE),
    (80, 8, 'Producto 80', 'Descripción de ejemplo.', 3.50, TRUE),
    (81, 8, 'Producto 81', 'Descripción de ejemplo.', 4.00, TRUE),
    (82, 8, 'Producto 82', 'Descripción de ejemplo.', 5.50, TRUE);

SELECT setval(pg_get_serial_sequence('categorias', 'id'), (SELECT MAX(id) FROM categorias));
SELECT setval(pg_get_serial_sequence('productos', 'id'),  (SELECT MAX(id) FROM productos));
