-- Extension para UUIDs (si se usa PostgreSQL < 13; en >= 13 gen_random_uuid() es nativo)
CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- 1. Tabla de Usuarios (opcional: los pedidos admiten compra como invitado)
CREATE TABLE usuarios (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email VARCHAR(150) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    nombre VARCHAR(100) NOT NULL,
    telefono VARCHAR(20),
    created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

-- 2. Categorías y Productos
CREATE TABLE categorias (
    id SERIAL PRIMARY KEY,
    nombre VARCHAR(50) NOT NULL,
    orden INT NOT NULL DEFAULT 0,
    activa BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_categorias_nombre UNIQUE (nombre)
);

CREATE TABLE productos (
    id SERIAL PRIMARY KEY,
    categoria_id INT NOT NULL REFERENCES categorias(id) ON DELETE RESTRICT,
    nombre VARCHAR(100) NOT NULL,
    descripcion TEXT,
    precio_unitario NUMERIC(10, 2) NOT NULL CHECK (precio_unitario >= 0),
    imagen_url VARCHAR(255),
    disponible BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE INDEX idx_productos_categoria_id ON productos(categoria_id);

-- 3. Pedidos
-- Número de pedido legible: el servicio lo formatea como 'P-' || LPAD(nextval(...)::text, 6, '0')
CREATE SEQUENCE pedidos_numero_seq START 1;

CREATE TABLE pedidos (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    usuario_id UUID REFERENCES usuarios(id) ON DELETE RESTRICT, -- NULL = compra como invitado
    nombre_cliente VARCHAR(100) NOT NULL,
    email_contacto VARCHAR(150) NOT NULL,
    telefono_contacto VARCHAR(20),
    numero_pedido VARCHAR(10) NOT NULL UNIQUE,
    codigo_verificacion CHAR(4) NOT NULL CHECK (codigo_verificacion ~ '^[0-9]{4}$'),
    estado VARCHAR(20) NOT NULL DEFAULT 'PENDIENTE_PAGO'
        CHECK (estado IN ('PENDIENTE_PAGO', 'PAGADO', 'EN_PREPARACION', 'LISTO', 'ENTREGADO', 'CANCELADO')),
    total NUMERIC(10, 2) NOT NULL CHECK (total >= 0),
    fecha_pedido TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

-- Índice clave para buscar rápidamente pedidos por correo
CREATE INDEX idx_pedidos_email_contacto ON pedidos(email_contacto);
CREATE INDEX idx_pedidos_usuario_id ON pedidos(usuario_id);

-- 4. Detalle del Pedido
CREATE TABLE detalles_pedido (
    id BIGSERIAL PRIMARY KEY,
    pedido_id UUID NOT NULL REFERENCES pedidos(id) ON DELETE CASCADE,
    producto_id INT NOT NULL REFERENCES productos(id) ON DELETE RESTRICT,
    nombre_producto_historico VARCHAR(100) NOT NULL,
    cantidad INT NOT NULL CHECK (cantidad > 0),
    precio_unitario_historico NUMERIC(10, 2) NOT NULL CHECK (precio_unitario_historico >= 0),
    subtotal NUMERIC(10, 2) NOT NULL CHECK (subtotal >= 0),
    notas TEXT,
    CONSTRAINT chk_subtotal CHECK (subtotal = cantidad * precio_unitario_historico)
);

CREATE INDEX idx_detalles_pedido_id ON detalles_pedido(pedido_id);

-- 5. Pagos (varios intentos por pedido; nunca se almacenan datos de tarjeta)
CREATE TABLE pagos (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    pedido_id UUID NOT NULL REFERENCES pedidos(id) ON DELETE RESTRICT,
    metodo_pago VARCHAR(50) NOT NULL, -- ej: 'TARJETA', 'BIZUM', 'STRIPE'
    estado VARCHAR(20) NOT NULL DEFAULT 'PENDIENTE'
        CHECK (estado IN ('PENDIENTE', 'COMPLETADO', 'FALLIDO', 'REEMBOLSADO')),
    pasarela_transaccion_id VARCHAR(100),
    monto NUMERIC(10, 2) NOT NULL CHECK (monto >= 0),
    fecha_pago TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_pagos_pedido_id ON pagos(pedido_id);

-- 6. Cola de Impresión para la Tienda
CREATE TABLE tickets_impresion (
    id BIGSERIAL PRIMARY KEY,
    pedido_id UUID NOT NULL UNIQUE REFERENCES pedidos(id) ON DELETE CASCADE,
    estado_impresion VARCHAR(20) NOT NULL DEFAULT 'PENDIENTE' CHECK (estado_impresion IN ('PENDIENTE', 'IMPRESO', 'ERROR')),
    intentos INT NOT NULL DEFAULT 0,
    fecha_impresion TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_tickets_pendientes ON tickets_impresion(estado_impresion) WHERE estado_impresion = 'PENDIENTE';
