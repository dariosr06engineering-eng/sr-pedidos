-- Activa la seguridad por filas (RLS) en todas las tablas del esquema.
--
-- La aplicación no la necesita: se conecta como dueña de las tablas y el dueño no está sujeto
-- a RLS, así que todo sigue funcionando igual. Sirve para Supabase: su API REST automática
-- (PostgREST) publica las tablas del esquema «public» con la clave anónima del proyecto. Con RLS
-- activado y sin ninguna política, esa API no puede leer ni escribir nada: los pedidos (con
-- nombre, email y teléfono) solo son accesibles a través del backend.
--
-- Se salta la tabla de historial de Flyway: Flyway la tiene bloqueada mientras aplica esta
-- migración (cambiarla aquí se quedaría esperando para siempre). Solo guarda los nombres de
-- las migraciones, sin datos de clientes.
DO $$
DECLARE
    t record;
BEGIN
    FOR t IN SELECT tablename FROM pg_tables
             WHERE schemaname = current_schema() AND tablename <> 'flyway_schema_history' LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t.tablename);
    END LOOP;
END $$;
