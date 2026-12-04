-- =====================================================================================
-- DATOS SIMULADOS PARA PROBAR EL PANEL (NO es una migración: Flyway no lo ejecuta)
--
--  1. Estadísticas de ventas de los ÚLTIMOS 3 AÑOS hasta ayer (tablas ventas_dia y
--     ventas_dia_producto: solo totales y unidades, sin datos personales).
--     - Lunes a jueves: menos pedidos; viernes a domingo: más.
--     - Las secciones "solo noche" («Productos de finde noche» en la carta de ejemplo) solo se venden de viernes a domingo.
--     - Las ventas crecen poco a poco con los años.
--     - Precios y nombres: los de la carta actual de la base de datos.
--     - No toca los días que ya tengan ventas guardadas.
--  2. Unos pedidos de HOY con nombres inventados (para ver la lista del panel): entregados,
--     pendientes de recoger y uno por teléfono sin cobrar. Gastan números de la secuencia real.
--     Llevan referencia_pago 'simulado-…' para poder borrarlos (borrar-ventas.sql).
--
-- Ejecutar (con Docker, desde la carpeta del proyecto):
--   docker compose cp backend\scripts\ventas-simuladas.sql db:/tmp/s.sql
--   docker compose exec db psql -U pedidos -d app_db -v ON_ERROR_STOP=1 -f /tmp/s.sql
-- Borrar todo lo simulado:  backend\scripts\borrar-ventas.sql  (⚠️ antes de abrir al público)
-- =====================================================================================

BEGIN;

SELECT setseed(0.2026);

-- Productos de la carta con un "peso" (unos se piden más que otros)
CREATE TEMP TABLE sim_prod ON COMMIT DROP AS
SELECT p.id, p.nombre, p.precio_unitario AS precio, c.solo_noche,
       (1 + floor(random() * 5))::int AS peso
FROM productos p JOIN categorias c ON c.id = p.categoria_id
WHERE p.precio_unitario > 0;

CREATE TEMP TABLE sim_linea (jornada DATE, producto VARCHAR(100), unidades INT, importe NUMERIC(10,2)) ON COMMIT DROP;
CREATE TEMP TABLE sim_dia (jornada DATE PRIMARY KEY, total NUMERIC(10,2), pedidos INT) ON COMMIT DROP;

DO $$
DECLARE
    hoy      DATE := (now() AT TIME ZONE 'Europe/Madrid' - INTERVAL '3 hours')::date;  -- jornada de 03:00 a 03:00
    inicio   DATE := hoy - INTERVAL '3 years';
    d        DATE;
    finde    BOOLEAN;
    n        INT;
    lineas   INT;
    tot      NUMERIC(10,2);
    tot_ped  NUMERIC(10,2);
    pr       RECORD;
    cant     INT;
    crec     NUMERIC;
    peso_tot INT;
    r        NUMERIC;
BEGIN
    d := inicio;
    WHILE d < hoy LOOP
        IF NOT EXISTS (SELECT 1 FROM ventas_dia WHERE jornada = d) THEN
            finde := extract(isodow FROM d) >= 5;                        -- viernes, sábado, domingo
            crec  := 0.75 + 0.25 * ((d - inicio)::numeric / 365);        -- de 0,75 a 1,5 en 3 años
            n := round((CASE WHEN finde THEN 32 + random() * 26 ELSE 14 + random() * 16 END) * crec);
            SELECT sum(peso) INTO peso_tot FROM sim_prod WHERE finde OR NOT solo_noche;
            tot := 0;
            FOR i IN 1..n LOOP
                lineas := 1 + floor(random() * 3);
                tot_ped := 0;
                FOR j IN 1..lineas LOOP
                    -- Elegir un producto según su peso
                    r := random() * peso_tot;
                    SELECT * INTO pr FROM (
                        SELECT sp.*, sum(sp.peso) OVER (ORDER BY sp.id) AS acum
                        FROM sim_prod sp WHERE finde OR NOT sp.solo_noche) x
                    WHERE acum >= r ORDER BY acum LIMIT 1;
                    cant := CASE WHEN random() < 0.8 THEN 1 ELSE 2 END;
                    INSERT INTO sim_linea VALUES (d, pr.nombre, cant, cant * pr.precio);
                    tot_ped := tot_ped + cant * pr.precio;
                END LOOP;
                tot := tot + tot_ped;
            END LOOP;
            INSERT INTO sim_dia VALUES (d, tot, n);
        END IF;
        d := d + 1;
    END LOOP;
END $$;

INSERT INTO ventas_dia (jornada, total, pedidos)
SELECT jornada, total, pedidos FROM sim_dia;

INSERT INTO ventas_dia_producto (jornada, producto, unidades, importe)
SELECT jornada, producto, sum(unidades), sum(importe)
FROM sim_linea GROUP BY jornada, producto;

-- ----------------------------------------------------------------------------------------
-- Pedidos de HOY (nombres inventados), repartidos entre las 12:00 (o el inicio de la
-- jornada) y ahora. Sin productos de noche, para que valgan a cualquier hora.
-- ----------------------------------------------------------------------------------------
DO $$
DECLARE
    nombres  TEXT[] := ARRAY['Lucía Romero','Antonio Gómez','Carmen Ruiz','Javier Moreno','Marta Navarro',
                             'Pablo Torres','Rosa Jiménez','Daniel Ortega','Elena Castillo','Miguel Herrera'];
    origenes TEXT[] := ARRAY['ONLINE','ONLINE','LOCAL','ONLINE','ONLINE','ONLINE','ONLINE','TELEFONO','ONLINE','ONLINE'];
    metodos  TEXT[] := ARRAY['TARJETA','BIZUM','EFECTIVO','TARJETA','GOOGLE_PAY','TARJETA','BIZUM',NULL,'APPLE_PAY','TARJETA'];
    ahora    TIMESTAMPTZ := now();
    jornada  DATE := (now() AT TIME ZONE 'Europe/Madrid' - INTERVAL '3 hours')::date;
    desde    TIMESTAMPTZ;
    t        TIMESTAMPTZ;
    pid      UUID;
    tot      NUMERIC(10,2);
    pr       RECORD;
    cant     INT;
    estado   TEXT;
    n        INT := array_length(nombres, 1);
BEGIN
    desde := GREATEST((jornada + TIME '12:00') AT TIME ZONE 'Europe/Madrid',
                      (jornada + TIME '03:05') AT TIME ZONE 'Europe/Madrid');
    IF desde > ahora - INTERVAL '10 minutes' THEN
        desde := (jornada + TIME '03:05') AT TIME ZONE 'Europe/Madrid';
    END IF;
    FOR i IN 1..n LOOP
        t := desde + (ahora - desde) * i / (n + 1);
        -- Los 3 últimos online están pendientes de recoger; el de teléfono, sin cobrar
        estado := CASE WHEN origenes[i] = 'TELEFONO' THEN 'PENDIENTE_PAGO'
                       WHEN i > n - 3 THEN 'PAGADO'
                       ELSE 'ENTREGADO' END;
        pid := gen_random_uuid();
        INSERT INTO pedidos (id, nombre_cliente, email_contacto, telefono_contacto, numero_pedido,
                             codigo_verificacion, estado, total, fecha_pedido, recogida_estimada,
                             entregado_en, referencia_pago, origen, productos_no_incluidos)
        VALUES (pid, nombres[i],
                CASE WHEN origenes[i] = 'ONLINE' THEN 'cliente' || i || '@example.com' END,
                '600 000 ' || lpad((100 + i)::text, 3, '0'),
                'P-' || lpad(nextval('pedidos_numero_seq')::text, 6, '0'),
                lpad(floor(random() * 10000)::int::text, 4, '0'),
                estado, 0, t, t + INTERVAL '45 minutes',
                CASE WHEN estado = 'ENTREGADO' THEN t + INTERVAL '40 minutes' END,
                'simulado-' || pid, origenes[i], '[]'::jsonb);

        tot := 0;
        FOR j IN 1..(1 + floor(random() * 3))::int LOOP
            SELECT * INTO pr FROM sim_prod WHERE NOT solo_noche ORDER BY random() * peso DESC LIMIT 1;
            cant := CASE WHEN random() < 0.75 THEN 1 ELSE 2 END;
            INSERT INTO detalles_pedido (pedido_id, producto_id, nombre_producto_historico, cantidad,
                                         precio_unitario_historico, subtotal)
            VALUES (pid, pr.id, pr.nombre, cant, pr.precio, cant * pr.precio);
            tot := tot + cant * pr.precio;
        END LOOP;
        UPDATE pedidos SET total = tot WHERE id = pid;

        IF metodos[i] IS NOT NULL THEN
            INSERT INTO pagos (pedido_id, metodo_pago, estado, pasarela_transaccion_id, monto, fecha_pago)
            VALUES (pid, metodos[i], 'COMPLETADO',
                    CASE WHEN origenes[i] = 'ONLINE' THEN 'simulado-' || pid END, tot,
                    CASE WHEN origenes[i] = 'ONLINE' THEN t ELSE t + INTERVAL '40 minutes' END);
        END IF;
        INSERT INTO tickets_impresion (pedido_id) VALUES (pid);
    END LOOP;
END $$;

SELECT count(*) AS dias_simulados, min(jornada) AS desde, max(jornada) AS hasta, sum(total) AS total_euros
FROM ventas_dia;
SELECT numero_pedido, origen, estado, total FROM pedidos
WHERE referencia_pago LIKE 'simulado-%' ORDER BY fecha_pedido;

COMMIT;
