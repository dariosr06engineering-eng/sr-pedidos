-- =====================================================================================
-- BORRA TODO LO SIMULADO (⚠️ ejecutarlo ANTES de abrir la web al público)
--  - TODAS las estadísticas de ventas (ventas_dia y ventas_dia_producto), simuladas o no.
--  - Los pedidos simulados de ventas-simuladas.sql (referencia_pago 'simulado-…') con sus
--    líneas, pagos y tickets. Los pedidos reales no se tocan.
-- La numeración de pedidos NO se reinicia (los números gastados no se repiten).
--
-- Ejecutar (con Docker, desde la carpeta del proyecto):
--   docker compose cp backend\scripts\borrar-ventas.sql db:/tmp/b.sql
--   docker compose exec db psql -U pedidos -d app_db -v ON_ERROR_STOP=1 -f /tmp/b.sql
-- =====================================================================================

BEGIN;

DELETE FROM pagos WHERE pedido_id IN (SELECT id FROM pedidos WHERE referencia_pago LIKE 'simulado-%');
DELETE FROM pedidos WHERE referencia_pago LIKE 'simulado-%';   -- líneas y tickets se borran en cascada
DELETE FROM cobros_procesados WHERE referencia_pago LIKE 'simulado-%';   -- (desde la migración V13)
DELETE FROM ventas_dia;                                         -- sus productos se borran en cascada

SELECT (SELECT count(*) FROM ventas_dia) AS dias_con_ventas,
       (SELECT count(*) FROM pedidos WHERE referencia_pago LIKE 'simulado-%') AS pedidos_simulados;

COMMIT;
