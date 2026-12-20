# Respuesta automática por WhatsApp y SMS (Android)

App Android que, cuando una llamada de uno de los números que eliges suena sin contestar durante
un número de tonos (o de segundos) que tú fijas, envía a ese número el mismo mensaje por WhatsApp
y por SMS (cada canal se puede activar o desactivar), elegido de tu lista de mensajes
predeterminados. El SMS sale al momento aunque el móvil esté bloqueado; el WhatsApp sigue las
reglas de bloqueo explicadas abajo.

## Cómo funciona

1. La app escucha el estado del teléfono. Cuando una llamada entrante empieza a sonar, cuenta el tiempo.
2. Si la llamada se contesta, no hace nada.
3. Si deja de sonar sin contestarse (cuelga quien llama o la rechazas), comprueba:
   - que el número está en tu lista, y
   - que ha sonado al menos el umbral configurado (tonos × segundos por tono, o segundos).
4. Abre WhatsApp con el mensaje ya escrito para ese número, y un servicio de accesibilidad pulsa
   **Enviar** y vuelve a la pantalla de inicio.

Detalles importantes:

- **Tonos**: Android no informa de los tonos, así que se calculan a partir del tiempo. En España
  un tono dura unos 5 segundos (ajustable en "Segundos por tono").
- **Móvil bloqueado**: si el bloqueo no pide PIN, patrón ni huella (solo deslizar, o Smart Lock
  activo porque estás en casa o con un dispositivo de confianza), la app enciende la pantalla,
  envía el mensaje y vuelve a bloquear. Con PIN, patrón o huella Android no deja abrir WhatsApp
  a ninguna app: el mensaje espera y se envía en cuanto desbloquees (caduca a las 6 horas).
- **Plan B**: si el servicio de accesibilidad no está activo, o no encuentra el botón Enviar en
  30 segundos (por ejemplo, porque WhatsApp ha cambiado su diseño), te deja una notificación;
  al tocarla se abre WhatsApp con el mensaje escrito y solo tienes que pulsar Enviar.
- Los mensajes predeterminados empiezan por "Mensaje automático:" para que quien llama sepa
  que no lo has escrito tú en ese momento. Puedes cambiarlos.
- Se usa con tu propia cuenta de WhatsApp (o WhatsApp Business, seleccionable). WhatsApp no
  ofrece una forma oficial de enviar mensajes automáticos desde cuentas personales; esta app
  simula la pulsación de Enviar, así que úsala con moderación.

## Instalación

1. Descarga el APK desde el móvil con este enlace, que siempre apunta a la última versión:
   https://github.com/asap3210/AutomaticWhatsAppReply/releases/latest/download/RespuestaWhatsApp.apk
2. Pásalo al móvil y ábrelo. Android pedirá permitir "instalar apps de origen desconocido".
3. Abre la app. Un asistente te lleva solo a cada pantalla de Ajustes que hace falta y te dice
   qué pulsar (permisos, accesibilidad, "Permitir ajustes restringidos" y batería). Si lo
   cierras, puedes volver a lanzarlo con el botón **Asistente** de la sección **1. Permisos**.
   Lo que hace el asistente, por si lo prefieres a mano:
   - **Conceder permisos de llamadas y notificaciones**.
   - **Activar el servicio de accesibilidad**. En Android 13 o superior, al estar instalada fuera
     de Play Store, puede salir como "Ajuste restringido". Ve a Ajustes → Aplicaciones →
     Respuesta WhatsApp → menú ⋮ → **Permitir ajustes restringidos**, y vuelve a activarlo.
   - **Quitar la optimización de batería**, para que Android no cierre la app.
4. En **2. Cuándo enviar** elige tonos o segundos, el prefijo de país (34 para España) y pulsa
   **Guardar**.
5. En **3. Mensajes predeterminados** revisa, edita (botón Editar), borra o añade mensajes.
6. En **4. Números seleccionados** añade los números (desde la agenda o a mano) y elige qué
   mensaje recibe cada uno. Con **🕒 Horario** eliges para cada persona en qué horas se le responde
   (puede cruzar la medianoche, p. ej. 22:00 a 07:00); fuera de ese horario no se le envía nada. Con **Probar envío** puedes comprobar que el envío automático funciona.

El **Registro** al final de la pantalla muestra qué ha pasado con cada llamada.

## Compilar

El APK se compila automáticamente en GitHub Actions con cada push. En local:

```
./gradlew assembleRelease
```

Requiere el Android SDK (compileSdk 35) y JDK 17 o superior.
