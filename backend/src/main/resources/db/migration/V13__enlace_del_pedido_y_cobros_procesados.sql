-- 1) Enlace para consultar el pedido («Mi pedido»): cada pedido tiene un código secreto largo y
--    aleatorio (64 caracteres hexadecimales, 244 bits al azar) que va en el enlace que se le da al
--    cliente: /#/mi-pedido/<token>. Quien tenga el enlace ve el pedido; no se puede adivinar.
--    Los pedidos que ya existen reciben uno al aplicar la migración (DEFAULT se calcula fila a fila).
ALTER TABLE pedidos
    ADD COLUMN token_consulta CHAR(64) NOT NULL
        DEFAULT (replace(gen_random_uuid()::text, '-', '') || replace(gen_random_uuid()::text, '-', ''));
ALTER TABLE pedidos ADD CONSTRAINT uk_pedidos_token_consulta UNIQUE (token_consulta);

-- 2) Cobros de la pasarela que ya se convirtieron en un pedido. El informe semanal borra los
--    pedidos, pero esta tabla NO se borra: así un pago antiguo (el mismo enlace de vuelta de Stripe
--    o un aviso reenviado) no vuelve a crear el pedido cuando el original ya se ha vaciado.
--    Sin datos personales: solo el identificador del cobro y el número de pedido.
CREATE TABLE cobros_procesados (
    referencia_pago VARCHAR(255) PRIMARY KEY,
    numero_pedido   VARCHAR(10)  NOT NULL,
    procesado_en    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

INSERT INTO cobros_procesados (referencia_pago, numero_pedido, procesado_en)
SELECT referencia_pago, numero_pedido, COALESCE(fecha_pedido, now())
FROM pedidos
WHERE referencia_pago IS NOT NULL;
