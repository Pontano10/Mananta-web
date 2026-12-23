# Encender la facturación con VeriFactu

Hoy está **apagada**. No hay que hacer nada para que siga así. Cuando se quiera usar, por este orden:

1. **Con la gestoría:** forma jurídica y NIF con los que Mananta actúa como **productor**; qué entidades facturan de
   verdad (cuotas y donativos no llevan factura) y con qué IVA.
2. **Revisar la norma y los esquemas.** Comparar los tres XSD de `backend/src/test/resources/aeat` con los publicados en
   la sede de la AEAT y mirar si hay versión nueva o cambios por la factura electrónica (S51).
3. **Certificado electrónico** de Mananta en formato PKCS#12 y **apoderamiento** de cada entidad para que Mananta envíe
   sus registros. El fichero se monta en el servidor; nunca va a Git.
4. **Ensayo:** `MANANTA_FACTURACION_ENTORNO=PRUEBAS` y las demás variables de `.env.example`. Emitir, rectificar, anular y
   leer el QR con el móvil contra el entorno de pruebas de la AEAT. Las facturas de ensayo llevan su propia numeración
   y la marca «PRUEBA», y dejan de verse al pasar a producción.
5. **Declaración responsable:** revisar su texto con la gestoría, poner fecha y lugar y publicarla también fuera de la
   aplicación (web o contrato). La firma el productor: certificar un sistema que no cumple es sancionable.
6. **Producción:** `MANANTA_FACTURACION_ENTORNO=PRODUCCION` y `MANANTA_FACTURACION_HABILITADA=true`. Cada entidad activa
   después «Facturación» en Configuración.

Si falta algún dato, la aplicación no arranca y dice qué variable falta. Una vez emitida una factura real, **no se
vuelve a apagar** sin comprobar antes que no quedan registros pendientes de envío: apagado, tampoco se envían.

Cualquier cambio en `es.mananta.facturacion` que afecte a los registros obliga a subir
`MANANTA_FACTURACION_VERSION` y a renovar la declaración responsable.
