-- Pasarela de pago real (Stripe). El pedido se crea cuando la pasarela confirma el pago; cada
-- pedido sale de un único cobro (referencia_pago = sesión de la pasarela), así que un mismo pago
-- nunca puede crear dos pedidos aunque el aviso de la pasarela y el regreso del cliente lleguen a la vez.
ALTER TABLE pedidos ADD COLUMN referencia_pago VARCHAR(255);
ALTER TABLE pedidos ADD CONSTRAINT uq_pedidos_referencia_pago UNIQUE (referencia_pago);

-- Los identificadores de la pasarela pueden ser largos (Stripe: hasta 255 caracteres)
ALTER TABLE pagos ALTER COLUMN pasarela_transaccion_id TYPE VARCHAR(255);
