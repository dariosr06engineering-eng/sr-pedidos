-- Carta de ejemplo de Pedidos SR: secciones y productos genéricos («Sección 1», «Producto 1»…).
-- El número de cada producto es su id. Los IDs son fijos: los tests y la documentación se refieren a ellos.
-- Para un negocio real, sustituye esta carta por la suya en una migración nueva.

INSERT INTO categorias (id, nombre, orden, activa) VALUES
    (1, 'Sección 1', 1, TRUE),
    (2, 'Sección 2', 2, TRUE),
    (3, 'Sección 3', 3, TRUE),
    (6, 'Sección 4', 4, TRUE),
    -- Solo de noche (viernes a domingo, ver V4). Las secciones de mañana y de tarde llegan en V15.
    (4, 'Productos de finde noche', 7, TRUE);

INSERT INTO productos (id, categoria_id, nombre, descripcion, precio_unitario, disponible) VALUES
    (1, 1, 'Producto 1', 'Descripción de ejemplo.', 7.00, TRUE),
    (2, 1, 'Producto 2', 'Descripción de ejemplo.', 14.00, TRUE),
    (3, 1, 'Producto 3', 'Descripción de ejemplo.', 17.00, TRUE),
    (4, 1, 'Producto 4', 'Descripción de ejemplo.', 11.80, TRUE),
    (10, 2, 'Producto 10', 'Descripción de ejemplo.', 9.00, TRUE),
    (11, 2, 'Producto 11', 'Descripción de ejemplo.', 4.50, TRUE),
    (20, 3, 'Producto 20', 'Descripción de ejemplo.', 2.00, TRUE),
    (21, 3, 'Producto 21', 'Descripción de ejemplo.', 3.00, TRUE),
    (22, 3, 'Producto 22', 'Descripción de ejemplo.', 3.50, TRUE),
    (23, 3, 'Producto 23', 'Descripción de ejemplo.', 3.50, TRUE),
    (24, 3, 'Producto 24', 'Descripción de ejemplo.', 2.50, TRUE),
    (25, 3, 'Producto 25', 'Descripción de ejemplo.', 3.50, TRUE),
    (26, 3, 'Producto 26', 'Descripción de ejemplo.', 4.00, TRUE),
    (30, 4, 'Producto 30', 'Descripción de ejemplo.', 4.50, TRUE),
    (31, 4, 'Producto 31', 'Descripción de ejemplo.', 6.50, TRUE),
    (32, 4, 'Producto 32', 'Descripción de ejemplo.', 5.00, TRUE),
    (33, 4, 'Producto 33', 'Descripción de ejemplo.', 6.50, TRUE),
    (34, 4, 'Producto 34', 'Descripción de ejemplo.', 6.00, TRUE),
    (35, 4, 'Producto 35', 'Descripción de ejemplo.', 5.50, TRUE),
    (36, 4, 'Producto 36', 'Descripción de ejemplo.', 6.00, TRUE),
    (37, 4, 'Producto 37', 'Descripción de ejemplo.', 6.00, TRUE),
    (38, 4, 'Producto 38', 'Descripción de ejemplo.', 6.50, TRUE),
    (39, 4, 'Producto 39', 'Descripción de ejemplo.', 5.50, TRUE),
    (40, 4, 'Producto 40', 'Descripción de ejemplo.', 6.50, TRUE),
    (41, 4, 'Producto 41', 'Descripción de ejemplo.', 4.50, TRUE),
    (42, 4, 'Producto 42', 'Descripción de ejemplo.', 3.50, TRUE),
    (50, 4, 'Producto 50', 'Descripción de ejemplo.', 5.50, TRUE),
    (51, 4, 'Producto 51', 'Descripción de ejemplo.', 6.50, TRUE),
    (52, 4, 'Producto 52', 'Descripción de ejemplo.', 5.50, TRUE),
    (60, 6, 'Producto 60', 'Descripción de ejemplo.', 2.00, TRUE),
    (61, 6, 'Producto 61', 'Descripción de ejemplo.', 2.00, TRUE),
    (62, 6, 'Producto 62', 'Descripción de ejemplo.', 1.00, TRUE);

-- Al insertar IDs explícitos hay que avanzar las secuencias SERIAL
SELECT setval(pg_get_serial_sequence('categorias', 'id'), (SELECT MAX(id) FROM categorias));
SELECT setval(pg_get_serial_sequence('productos', 'id'),  (SELECT MAX(id) FROM productos));
