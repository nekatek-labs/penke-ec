# Política de privacidad de Penké EC

**Última actualización:** 8 de septiembre de 2026

Penké EC es una aplicación independiente para firmar, verificar y validar documentos PDF con certificados digitales compatibles con Ecuador. Esta política explica qué información trata la aplicación.

## Tratamiento local

Los documentos PDF, certificados `.p12`/`.pfx`, contraseñas y datos introducidos para la firma se procesan localmente en el equipo del usuario. Penké no sube esos archivos ni las claves privadas a servidores propios.

El backend funciona únicamente en `127.0.0.1` y se comunica con la interfaz mediante un token de sesión local. La clave maestra de los datos protegidos se guarda en el almacén seguro del sistema operativo, como Windows Credential Manager.

## Comunicaciones externas

La aplicación puede consultar servicios oficiales necesarios para comprobar la vigencia o revocación de un certificado. También consulta GitHub Releases para detectar actualizaciones. Las actualizaciones se verifican mediante la firma criptográfica de Penké antes de instalarse.

Penké no utiliza publicidad, perfiles de seguimiento ni venta de datos personales.

## Historial y almacenamiento

Los perfiles de firma, preferencias e historial se almacenan localmente. El usuario puede eliminarlos desde el equipo y conserva control sobre los documentos generados.

## Terceros y licencia

Penké es software independiente y no es un producto oficial ni está afiliado a MINTEL Ecuador. Firma y valida con un motor propio basado en Apache PDFBox y Bouncy Castle.

Al validar un certificado, Penké consulta los servicios OCSP o CRL que indica el propio certificado. Si activas el QR verificable en un perfil, tras cada firma se publica en penke.nekateklabs.com un registro con los datos del sello (nunca el PDF, el certificado ni la contraseña). El detalle está en https://penke.nekateklabs.com/privacidad.

## Contacto

Para consultas sobre privacidad o seguridad, escribe a [hola@nekateklabs.com](mailto:hola@nekateklabs.com).
