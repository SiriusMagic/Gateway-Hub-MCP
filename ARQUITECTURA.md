# Arquitectura de Arka

```text
gateway-hub-mcp/
├── worker/                 # EJEMPLO opcional (Cloudflare Worker, MCP): Arka no lo usa y no se publica solo → worker/README.md
│   ├── src/
│   │   ├── index.ts            # Worker: solo HTTPS → Durable Object único ("main")
│   │   ├── store.ts            # Durable Object: SQLite (notas, config, agentes, métricas) + límites
│   │   ├── serve.ts            # Límites, tamaño, quién llama → /mcp o /admin
│   │   ├── agents.ts           # Propietario y agentes: tokens, apps permitidas, solo lectura
│   │   ├── auth.ts             # Comparación en tiempo constante, lectura del token, limitador, token fuerte
│   │   ├── mcp.ts              # MCP / JSON-RPC 2.0: filtra herramientas por agente y registra métricas
│   │   ├── router.ts           # Discriminador: prefijo → módulo; aísla fallos de cada módulo
│   │   ├── validate.ts         # Validación de argumentos con el esquema de la herramienta
│   │   ├── admin/              # Lo que puede hacer el propietario
│   │   │   ├── service.ts      # Lógica compartida (validación una sola vez): conectados, pausar todos, cerrar el hub
│   │   │   ├── layout.ts · views.ts · actions.ts   # Panel HTML /admin (sin JavaScript, sin cookies)
│   │   │   └── api.ts          # API JSON /api/admin/* para la app Android (token solo en cabecera, sin CORS)
│   │   └── modules/            # UNA CARPETA POR APP
│   │       ├── types.ts        # Contrato HubModule (lo único que un módulo necesita conocer)
│   │       ├── index.ts        # Lista de apps: añadir una = una línea
│   │       ├── notes/ · utils/ # Las apps del teléfono NO están aquí: solo hablan con Arka por IPC firmado
│   └── test/                   # node --test (sin dependencias)
├── android/                # Arka, la app del teléfono (Kotlin + Compose) → android/README.md
│   └── app/src/main/java/com/zirakusa/gatewayhub/
│       ├── data/NetGate.kt # LA ÚNICA PUERTA DE RED: exit (salida de la persona: encendida, https, sin redirecciones) y
│       │                   # models (Hugging Face: redirecciones solo dentro de huggingface.co y hf.co)
│       ├── data/InternetExit.kt  # «Salida a internet»: ExitRules (dirección, modelo, clave) e InternetExit (interruptor, clave, chat)
│       ├── data/ExitFilter.kt  # Lo que sale: ExitFilter (tapa códigos, claves, tarjetas y cuentas mirando juntos los mensajes o campos
│       │                   # que viajan juntos; privateSource: SMS, notificaciones, llamadas, contactos y Walkie-Talkie no se ofrecen)
│       │                   # y ExitBody (lo único que NetGate.exit escribe, siempre filtrado). Secrets.kt: el detector, de SMS 1.0.1
│       ├── data/CredentialWipe.kt  # Al actualizar, antes de red y pantalla: borra toda credencial, apaga servidores MCP y
│       │                   # tareas; se repite si falla y, sin terminar, la salida no abre. KeystoreSecret.kt: claves cifradas
│       ├── assistant/ExitSettings.kt  # La página, «Borrar todas las credenciales» y el aviso de revocarlas
│       ├── ui/States.kt · Loading.kt · Connectivity.kt  # «Estados y errores» (copia de familia/ui/States.kt con los colores
│       │                   # de MaterialTheme): vacío con acción, silueta de carga, error con salida
│       │                   # (Volver/Reintentar) y «Sin conexión» donde se usa la red
│       ├── MainActivity.kt · ShortcutActivity.kt · ShareActivity.kt  # El icono abre el asistente (una sola tarea). Lo único que otra
│       │                   # app puede abrir es ShareActivity: pasa texto y archivos a la caja, sin enviar ni escuchar
│       ├── assistant/local/ModelFolder.kt · ModelFolderAccess.kt · FolderModels.kt  # Carpeta compartida de modelos
│       │                   # (GGUF, Whisper .bin): se lee donde está; las descargas de voz van ahí verificadas
│       ├── assistant/ChatMessages.kt · ChatActions.kt  # Burbujas con popovers (copiar, reintentar, regenerar, origen) y barra superior
│       ├── assistant/LearnedIntents.kt · local/IntentStore.kt  # Frases que el modelo enseñó a las reglas (lucia-intenciones.json)
│       ├── assistant/IntentDataset.kt · local/DatasetStore.kt  # Dataset de frases (intents_dataset.lucia): intención
│       │                   # permitida → frases e idioma; lectura estricta, coincidencia sin red; carpeta compartida y respaldo interno
│       ├── assistant/local/DatasetPrompt.kt  # «Ampliar con IA»: el texto que se pide, por la salida a internet
│       ├── assistant/ApiChat.kt · ApiHands.kt  # Chat «API»: solo por InternetExit; nunca ofrece SMS ni notificaciones.
│       │                   # ApiHands (también en «Modelo»): abre cualquier app, pone música, botones de música y linterna
│       ├── assistant/InstalledApps.kt  # Puro: la app de la pantalla de inicio que la persona nombra («abre Spotify»)
│       ├── assistant/IntentRecovery.kt · RecoveryStore.kt · RecoveryViews.kt  # «Regenerar con tu IA» por la salida, a 0.1,
│       │                   # JSON object, catálogo en el prompt; esquema estricto, matched y ≥ 0,75, intención permitida de su app,
│       │                   # 1–3 variantes de 2–80; sin salida, saldo o red responde el modelo local (LocalFallback) con el mismo filtro
│       ├── assistant/LearnedRules.kt · local/LearnedStore.kt  # learned_intents.lucia (Descargas/model/ y respaldo, .part y
│       │                   # renombrar): reglas guardadas (sin choques con otra intención) y cambios de categoría trazables
│       │                   # + HumanRules: refuerzo humano (human_feedback, human_verified), primero en el motor, números por posición
│       ├── assistant/Categories.kt · Templates.kt · VolumeContext.kt  # Sistema/Cámara/Música/Vídeo; {contacto}/{cuerpo};
│       │                   # a quién va el volumen (música dicha → Stone; sonando Stone/Stone Video → ese; si no, Sistema)
│       ├── assistant/RsScreen.kt  # Reconocimiento de intenciones: tarjeta con totales, «Aprender intenciones nuevas» y
│       │                   # «Ampliar todas» (lote a lote, cancelable); categorías agrupadas → subpantalla con chips
│       │                   # (Todas/ES/EN/Con variables) y menú ⋮ por intención (reasignar, regenerar, eliminar variantes)
│       ├── assistant/SettingsScreen.kt  # Configuración: «Personalizar asistente», 6 secciones con subpantalla, búsqueda
│       │                   # (SettingsIndex) y ⓘ con el estado de Arka
│       ├── assistant/AssistantWorkspace.kt · ChatHistory.kt  # menú lateral (páginas, «Recientes» en chats.json solo
│       │                   # dentro de Arka, Nuevo chat y Configuración); SettingsKit.kt: tarjetas agrupadas y píldoras
│       ├── assistant/MissedIntents.kt · MissedViews.kt · local/MissedStore.kt  # «No reconocidas» (lucia-no-reconocidas.json,
│       │                   # solo dentro de Arka, sin duplicados) con «Enviar a tu IA» y «Analizar todo»
│       │                   # · HumanPicker.kt: «Aprobar y guardar» con chips y «Asignar herramienta» (ToolChoices por app, sin tokens)
│       ├── assistant/SpeechModels.kt · DictationSettings.kt  # Dictado: Cohere nano y 3 Whisper (DictationModes: tamaño, SHA‑256,
│       │                   # RamCheck), un recuadro por modelo; elegido → VoiceSource en vivo y archivo; salida de Small Q8
│       ├── assistant/CohereDictation.kt · local/CohereStore.kt  # Cohere Transcribe nano: dos archivos fijados, una descarga
│       │                   # (reanudable, tamaño y SHA‑256) y su motor (cpp/lucia_cohere.cpp)
│       ├── assistant/WhisperDictation.kt · cpp/lucia_whisper.cpp  # JNI dual sobre un whisper_context (shared_mutex):
│       │                   # live (greedy, 64 tokens) y fileOpen/fileChunk/fileClose (haz, contexto, segmentos y avance)
│       ├── assistant/asr/  # AsrRules (núcleos grandes, LiveChunker, Stitch, Pcm, Resampler, Transcript/SRT, FileModel),
│       │                   # FileTranscription (MediaCodec → 16 kHz por bloques), TranscribeQueue (cola reanudable) y
│       │                   # TranscribeService (Messenger con firma + ACT; responde en <app>.transcripts)
│       ├── assistant/refill/  # «Rellenado» mientras carga: RefillRules (puras: modos y límites, FailureLog sin duplicados,
│       │                   # NewFunction .newfuncion, RefillReport), RefillJob (JobScheduler con carga; Refiller: Grabadora
│       │                   # pending_transcripts → Transcriber, Stone metadata_* por MCP local, órdenes con la salida o el
│       │                   # modelo local → reglas que adopta RecoveryStore al abrir) y RefillCard (Ajustes e historial)
│       ├── assistant/security/ # MCP › Puertos: SecurityRules (puras: puertos conocidos y riesgo, AccessLogs/AccessStats del
│       │                   # historial de accesos de la familia), Protocols (puro: protocolo por el saludo del puerto,
│       │                   # sin enviar nada), PortScanner (127.0.0.1 y la IP propia, nunca otro aparato; abierto = responde
│       │                   # dos veces y no es una conexión del escáner consigo mismo), AppAudit (puro:
│       │                   # entradas y protocolos de cada app, permisos delicados, avisos; SecurityCheck), AppInspector
│       │                   # (lo lee del PackageManager), CrashLog (errores que cerraron Arka, files/crashes.txt; ArkaApp
│       │                   # lo instala) y SecurityScreen; los registros llegan por el canal con firma (`access_log`)
│       ├── ui/ArkaPalette.kt · Theme.kt · PocketKit.kt  # Diseño adaptado de PocketPal (MIT): paleta clara/oscura
│       │                   # (ArkaAppearance), Inter/Fraunces/JetBrains Mono (OFL), ReasoningBlock, InputSlider, PocketDialog
│       ├── assistant/local/GenerationSettings.kt · GenerationStore.kt  # Ajustes por modelo (puros, validados) → JNI
│       ├── assistant/local/ReplyParts.kt · VisionFiles.kt  # <think> aparte, métricas tok/s y TTFT; mmproj por familia
│       ├── assistant/bench/ # Benchmark local (BenchRules puras, BenchRunner, BenchScreen); benchmarks.json, nada sale
│       ├── assistant/attach/ # Adjuntos y «Compartir con» (AttachRules puras, AttachTray en memoria, selectores del sistema)
│       ├── assistant/agent/ # Fase 2: MemoryRules, SkillRules, ScheduleRules, ServerRules/RemoteMcpRules (puras);
│       │                   # AgentStore (memory.json, skills.json, tasks.json, mcp_servers.json; secretos en KeystoreSecret),
│       │                   # TaskAlarm (AlarmManager → TaskJob de JobScheduler → API sin herramientas → notificación),
│       │                   # RemoteMcp (Streamable HTTP solo a la URL de la persona, sin redirecciones) y RemoteToolbox
│       │                   # (herramientas para ApiChat: «Confirmar» salvo las de confianza); AgentScreens
│       ├── assistant/BuildSkills.kt  # Frases de Herramientas 1.1.0 (doblado EMT, obra) y Brújula 1.1.0 (Alineación, Giro): leen la
│       │                       # frase sin normalizar. Measures (puro: «12 y 3/8 pulgadas» → 12.375in; Json), EmtOrder/EmtWords (recorridos y
│       │                       # desvíos), BuildOrder/BuildAsk/BuildMore (calculadoras, cuarto) y EmtSpeech/BuildSpeech/CompassSpeech (respuestas).
│       │                       # Pruebas con los esquemas y respuestas reales: android/app/src/test/resources/herramientas-1.1.0.json
│       ├── assistant/ArkaOrders.kt # Intenciones de las páginas de Arka (solo abren) y «guarda en tu memoria que…»
│       ├── assistant/ChatBar.kt # Dos chats (ChatKind: Asistente = reglas, Modelo = solo el modelo; historial propio)
│       │                   # y la barra: «+», el modelo que responde (LocalModels.choices), micrófono y enviar
│       ├── text/           # Texto para la familia (FAMILIA.md §12, Notas «Generar»): TextProvider (<id>.text, ACT + firma
│       │                   # en cada call), TextService (rules → modelo local → API; regenerar: reglas al final; tiempo
│       │                   # límite y cancel), TextRequest (lectura estricta), TextRules/TextUnits (listas de cantidades,
│       │                   # suma solo lo mismo en la misma unidad), TextIntegrity (sin números nuevos ni unidades o
│       │                   # marcadores perdidos), TextPrompt (texto como datos) y TextLog (sin texto, últimas 50)
│       ├── assistant/local/PhoneMcp.kt  # Las herramientas de la familia por IPC firmado (status, connect/disconnect = su
│       │                   # interruptor IPC, access_log, tool) y PhoneMcpControls (Conexión IPC en todas y Permitir MCP local)
│       ├── assistant/local/IpcClient.kt · ChannelState.kt  # La única salida hacia las apps: comprueba su firma, abre la sesión (una por
│       │                   # app, renovada una vez por petición), firma tool y access_log y descarta respuestas sin firma válida.
│       │                   # ChannelState: lo que la app dice de su canal (hasta cuándo, por qué está apagado, dónde se enciende),
│       │                   # validado y recortado, y abrirla en esa pantalla; ChannelViews.kt lo pinta en MCP y en Puertos
│       ├── assistant/ToolStatus.kt · ChannelErrors.kt  # Puros: lo que está propuesto y no hecho, y cada rechazo, para la persona y para el modelo
│       ├── assistant/Meaning.kt  # Capa 2: la frase dicha de otra manera → palabras de Lucía; ejemplos por parecido
│       ├── assistant/local/Planner.kt  # Capa 3: el modelo encadena hasta 3 herramientas (lee al momento, cambia con «sí»)
│       ├── assistant/local/ToolGrammar.kt  # Gramáticas GBNF: el modelo solo escribe JSON con herramientas reales
│       └── assistant/      # Asistente: Words y Parser (español → orden, puros), Catalog (apps de la familia),
│                           # Brain (decide y actúa por Hands), Graph (árbol entrada → app → acción), node/ («Node»: lienzo infinito estilo n8n/Figma; NodeMap puro: capas, cámara 0,3–3×, cambios en JSON; NodeMapViewModel con StateFlow; NodeScreen y NodeDialogs pintan), Skills, StoneSkills, FamilySkills y MoreSkills (herramientas MCP de cada app como frases: las reglas de sentimiento, RS) y Speech (sus respuestas en español), AndroidHands (intents),
│                           # Ears (escucha una orden con el Whisper elegido; sin modelo pide descargar uno), Mic (micrófono
│                           # 16 kHz y nombres de contactos), Listening (nombre «Mocos»; WakeName.strip lo quita antes de la orden; EnergyGate),
│                           # Voice (TTS),
│                           # Tally (modo conteo, reglas puras), CountEars (escucha continua: cada frase a Whisper), Counting (pantalla) y
│                           # Volume (el volumen dicho dentro de cualquier orden), Brightness (brillo dicho, curva
│                           # % ↔ valor de Android),
│                           # Conversation («mejor no» deshace el último cambio; «en vez de X, Y» corrige la orden)
│                           # FollowUp (la lista recién leída: «colócalas en una sola», «la primera»)
└── .github/workflows/      # CI: npm ci, pruebas y npm audit
```

## Reglas

1. **Una sola puerta de red:** solo `data/NetGate.kt` abre conexiones y `InternetExit` decide si la salida está
   encendida. Nada de direcciones fijas de un proveedor de IA en el código (`SurfaceTest` lo comprueba).
2. **Ningún puerto abierto:** las apps solo hablan con Arka por IPC firmado (`FAMILIA.md` §3), nunca por un puerto, un
   relay ni el Worker. `SurfaceTest` falla si aparece un `ServerSocket`, un `bind` o algo parecido.
3. **Lo que se puede abrir desde fuera** está en la lista de `SurfaceTest`, cada cosa con su permiso de firma o del
   sistema; añadir algo exige cambiar esa prueba y decir quién lo llama.
4. **Sin secretos en el código ni en los registros.** Los de la persona, solo en `KeystoreSecret`. Los SMS y las
   notificaciones no salen; todo texto que sale pasa por `ExitFilter`.
5. Archivos cerca de 100 líneas; divídelos antes de 150.
6. **Lo que la persona configura, solo lo cambia la persona:** la salida a internet, las credenciales, la descarga de
   modelos, la memoria, las habilidades, las tareas y los servidores MCP no tienen
   herramienta para los modelos (ni en `ApiHands` ni por MCP): un modelo no puede añadirse datos, instrucciones,
   horarios ni direcciones. Sus intenciones de Lucía solo abren la página, salvo «guarda en tu memoria que…», que dice
   la persona (si lo propone un modelo, pide «sí»).
7. **Lo que propone un modelo pide «sí»** (`OriginRules`, falla cerrado): toda `Command` declara su `Origin`; una
   herramienta de la familia corre sola solo si está en `SkillEffects.READS`. La pista «solo lee» (`readOnlyHint`) de
   las apps de la familia se acepta porque llegan por IPC con la firma comprobada; la de los servidores MCP que añade
   la persona no cuenta nunca: solo su marca de confianza, y una respuesta de servidor en el chat hace que todo pida
   «Confirmar» hasta un chat nuevo.
