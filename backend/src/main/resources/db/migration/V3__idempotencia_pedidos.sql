-- Clave de idempotencia: identifica cada intento de pago del navegador.
-- Si la misma petición llega dos veces (doble clic, reintento tras un corte de red),
-- el backend devuelve el pedido ya registrado en lugar de crear uno duplicado.
ALTER TABLE pedidos ADD COLUMN clave_idempotencia UUID;
ALTER TABLE pedidos ADD CONSTRAINT uq_pedidos_clave_idempotencia UNIQUE (clave_idempotencia);
