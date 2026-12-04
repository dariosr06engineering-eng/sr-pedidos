-- La base de datos pasa a ser la ÚNICA fuente de la carta: la web la obtiene de GET /api/carta.

-- 1. Datos de presentación y horario de las categorías
ALTER TABLE categorias
    ADD COLUMN emoji      VARCHAR(16),
    ADD COLUMN nota       VARCHAR(200),
    ADD COLUMN detalle    VARCHAR(300),
    ADD COLUMN solo_noche BOOLEAN NOT NULL DEFAULT FALSE;

-- «Productos de finde noche»: solo se venden en la franja de noche (HORARIO_NOCHE_*)
UPDATE categorias SET solo_noche = TRUE, nota = 'Solo por la noche.' WHERE id = 4;

-- (Las columnas «emoji» son opcionales: la carta de ejemplo no usa ninguno.)

-- 2. Emoji opcional de cada producto y, en los productos que agrupan otros, lo que incluyen
--    (una línea por elemento; la web lo muestra en lugar de la descripción). La carta de ejemplo no usa ninguno.
ALTER TABLE productos
    ADD COLUMN emoji   VARCHAR(16),
    ADD COLUMN incluye TEXT;

-- 3. Extras (de momento solo informativos en la carta)
CREATE TABLE extras (
    id         SERIAL PRIMARY KEY,
    nombre     VARCHAR(50) NOT NULL UNIQUE,
    precio     NUMERIC(10, 2) NOT NULL CHECK (precio >= 0),
    orden      INT NOT NULL DEFAULT 0,
    disponible BOOLEAN NOT NULL DEFAULT TRUE
);

INSERT INTO extras (nombre, precio, orden) VALUES
    ('Extra 1', 0.60, 1), ('Extra 2', 0.70, 2), ('Extra 3', 0.70, 3), ('Extra 4', 2.00, 4), ('Extra 5', 1.50, 5),
    ('Extra 6', 1.50, 6), ('Extra 7', 2.00, 7), ('Extra 8', 1.20, 8), ('Extra 9', 1.00, 9), ('Extra 10', 2.00, 10),
    ('Extra 11', 1.00, 11), ('Extra 12', 1.00, 12), ('Extra 13', 2.00, 13), ('Extra 14', 1.00, 14);

-- 4. Productos pedidos que no entraron en el pedido (agotados / fuera de horario).
--    Se guardan para poder repetir el justificante y para el ticket del local.
ALTER TABLE pedidos ADD COLUMN productos_no_incluidos JSONB;
