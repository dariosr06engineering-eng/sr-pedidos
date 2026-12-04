-- Panel del personal del local.

-- 1. Configuración del servicio online (una sola fila, id = 1)
CREATE TABLE configuracion_local (
    id                     INT PRIMARY KEY CHECK (id = 1),
    pedidos_online_activos BOOLEAN NOT NULL DEFAULT TRUE,
    tiempo_espera_min      INT     NOT NULL DEFAULT 45 CHECK (tiempo_espera_min BETWEEN 5 AND 240),
    actualizado_en         TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO configuracion_local (id) VALUES (1);

-- 2. Cuentas del personal (de momento, una del local). Contraseña con hash Argon2.
CREATE TABLE personal (
    id            SERIAL PRIMARY KEY,
    usuario       VARCHAR(50)  NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    activo        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

-- 3. Pedidos: hora estimada de recogida (fecha + tiempo de espera del momento) y entrega
ALTER TABLE pedidos
    ADD COLUMN recogida_estimada TIMESTAMP WITH TIME ZONE,
    ADD COLUMN entregado_en      TIMESTAMP WITH TIME ZONE;

CREATE INDEX idx_pedidos_fecha ON pedidos(fecha_pedido);
