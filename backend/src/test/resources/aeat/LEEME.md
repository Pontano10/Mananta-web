# Esquemas oficiales de VeriFactu (AEAT)

Copias sin modificar de los esquemas que publica la AEAT, para validar en las pruebas los mensajes que genera Mananta.
**No editar**: si un mensaje no valida, se corrige el código. Origen (carpeta de `ws/` de la sede de la AEAT):
`https://www2.agenciatributaria.gob.es/static_files/common/internet/dep/aplicaciones/es/aeat/tike/cont/ws/`.

No se descargaron de la sede (la sesión no tenía acceso), sino del paquete npm `@waitron/verifactu`, que los
reproduce con fecha 2026-07-21. `SuministroInformacion.xsd` se comparó con el de otro paquete independiente
(`@inoguerols/verifactu`) y es idéntico. Antes de encender la facturación hay que compararlos con los de la sede.

| Fichero | SHA-256 |
|---|---|
| `SuministroInformacion.xsd` | `ee4c1655175644de44c4c25055ffeb8e5f4bb4bc3834ce8254d4222ef18c8aa1` |
| `SuministroLR.xsd` | `cbdac8d427cc5ab5d77ca48974cab0f35d6bb819c4c66db361681e3710aeba36` |
| `RespuestaSuministro.xsd` | `82acf80f785643caac13087aae66808ed721a13f08ca5218cf8ae81b695549ef` |
