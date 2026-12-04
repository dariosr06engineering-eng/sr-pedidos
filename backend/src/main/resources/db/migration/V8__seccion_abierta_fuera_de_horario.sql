-- Secciones "solo noche" (en la carta de ejemplo, «Productos de finde noche») abiertas a mano desde el panel fuera de su
-- horario. Mientras abierta_hasta esté en el futuro, sus productos se pueden pedir a cualquier
-- hora. NULL = se sigue el horario normal (por defecto, viernes a domingo de 20:00 a 03:00).
ALTER TABLE categorias ADD COLUMN abierta_hasta TIMESTAMP WITH TIME ZONE;
