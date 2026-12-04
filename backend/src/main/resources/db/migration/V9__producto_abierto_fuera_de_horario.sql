-- Productos "solo noche" (en la carta de ejemplo, los de «Productos de finde noche») encendidos a mano desde el panel fuera
-- de su horario. Mientras abierto_hasta esté en el futuro, ese producto se puede pedir aunque
-- no sea de noche. NULL = sigue el horario normal (o el de su sección).
ALTER TABLE productos ADD COLUMN abierto_hasta TIMESTAMP WITH TIME ZONE;
