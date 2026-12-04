-- Estadísticas de ventas para el panel (gráfico de ventas). Resumen de cada jornada SIN datos
-- personales: se conserva aunque el informe semanal borre los pedidos. Se rellena al cerrar cada
-- jornada (VentasService); solo cuenta lo cobrado.

CREATE TABLE ventas_dia (
    jornada DATE           PRIMARY KEY,               -- día de la jornada (de 03:00 a 03:00)
    total   NUMERIC(10, 2) NOT NULL CHECK (total >= 0),
    pedidos INT            NOT NULL CHECK (pedidos >= 0)
);

CREATE TABLE ventas_dia_producto (
    jornada  DATE           NOT NULL REFERENCES ventas_dia(jornada) ON DELETE CASCADE,
    producto VARCHAR(100)   NOT NULL,                  -- nombre del producto cuando se vendió
    unidades INT            NOT NULL CHECK (unidades > 0),
    importe  NUMERIC(10, 2) NOT NULL CHECK (importe >= 0),
    PRIMARY KEY (jornada, producto)
);
