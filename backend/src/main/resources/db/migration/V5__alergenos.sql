-- Alérgenos por producto (OPCIONAL: solo tiene sentido si se venden alimentos).
-- Reglamento UE 1169/2011, 14 alérgenos de declaración obligatoria. Códigos:
--   GLUTEN, CRUSTACEOS, HUEVO, PESCADO, CACAHUETES, SOJA, LACTEOS, FRUTOS_CASCARA,
--   APIO, MOSTAZA, SESAMO, SULFITOS, ALTRAMUCES, MOLUSCOS.
--
-- La API siempre devuelve la lista (vacía si no hay); la web solo los muestra si en
-- frontend/static/js/data.js se pone «mostrarAlergenos: true». La carta de ejemplo no lleva ninguno.
-- Ejemplo para un negocio de comida (en una migración nueva):
--   UPDATE productos SET alergenos = '["GLUTEN", "HUEVO"]', alergenos_confirmados = TRUE WHERE id = 30;

ALTER TABLE productos
    ADD COLUMN alergenos             JSONB   NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN alergenos_confirmados BOOLEAN NOT NULL DEFAULT FALSE;
