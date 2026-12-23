# AGENTS.md — joutio-sdk

SDK **technique** Maven de tous les services : BOM, starters microservice et Axon distribué,
observabilité, console d'exploitation. Aucun code applicatif, **aucun contrat métier**
([règle](../../docs/backend/contrats-et-build.md#propriété-des-contrats)).

Lire : `../../AGENTS.md`, puis [`docs/backend/axon.md`](../../docs/backend/axon.md) et
[`contrats-et-build.md`](../../docs/backend/contrats-et-build.md).

## Modules

Package racine `com.joutio`. Une release publie tous les modules à la même version.

| Module | Rôle |
|---|---|
| `joutio-parent` | BOM parent (Spring Boot 3.5.16 et correctifs de sécurité, Axon 4.13, Java 25, Lombok…), versions des artefacts du SDK, `build-info` hérité |
| `joutio-microservice-core` | types techniques partagés, dépendance des `*-domain` |
| `joutio-microservice-autoconfigure` | auto-configurations Spring |
| `joutio-microservice-starter` | point d'entrée des `*-infrastructure` (autoconfigure + `joutio-axon-starter`) |
| `joutio-axon-{starter,autoconfigure,deadline}` | Axon distribué : auto-configurations, transport Kafka, deadlines |
| `joutio-axon-grpc` | bus gRPC entre pods ([axon](../../docs/backend/axon.md#bus-grpc-entre-pods)) : serveur du pod, canaux vers les pairs, membership (`joutio.membership.MembershipService`, proto dans `src/main/protobuf`), sécurité M2M (jetons vérifiés gardés jusqu'à expiration), bus de commandes (`DistributedCommandBus` d'Axon sur `GrpcCommandRouter` et `GrpcCommandBusConnector`, `CommandGrpcService` côté pod cible, `CommandCodec`), bus de requêtes (`GrpcDistributedQueryBus` côté dispatcher, `QueryGrpcService` côté fournisseur, `QueryCodec`), `BusSerializer` : sérialiseur partagé des codecs du bus |
| `joutio-axon-test` | `JoutioAxonMatchers` pour `AggregateTestFixture`, `JoutioArchitectureRules` (règles ArchUnit de l'ADR 0004) |

Les services déclarent `joutio-microservice-core` (domain) et `joutio-microservice-starter`
(infrastructure), sans version : le BOM la fixe.

## Contenu de `microservice-core`

- `BaseProblem`, `ProblemCategory` et les problèmes génériques (`SearchableProblems`,
  `LanguageProblems`…). Statut HTTP d'une catégorie : `ProblemHttpStatus` (autoconfigure), seule table, utilisée par
  `GlobalExceptionHandler` et par le BFF : `VALIDATION`, `BUSINESS_INVALID_COMMAND` → 400, `PERMISSION` → 403,
  `BUSINESS_RESOURCE_MISSING` → 404, `BUSINESS_CONFLICT` → 409, `BUSINESS_QUOTA_EXCEEDED` → 429, `BUSINESS_AGGREGATE`,
  `TECHNICAL` → 500.
- `JoutioConstants` : identité du compte système (bot) `SYSTEM_USER_ID`, `SYSTEM_USER_EMAIL`,
  `SYSTEM_USER_NAME`.
- `Language` (`fr`/`en`, ISO 639-1, désérialisation stricte) : lue par son code en JSON (`@JsonCreator`) comme en
  variable de chemin ou paramètre (`LanguageConverter`, autoconfigure) ; un code inconnu lève
  `UnsupportedLanguageProblem` (400).
- `@AggregatePort` (`application.port`) : port secondaire qu'un handler de commande d'agrégat peut recevoir en paramètre
  (injecté par Axon), interne au service et synchrone ; `JoutioArchitectureRules.aggregatesDoNoIo` refuse tout autre
  port, et tout port dans l'état d'un agrégat.
- `org.jspecify:jspecify` (version dans `joutio-parent`) : `@Nullable` des contrats `*-domain`, lu par les contrats
  OpenAPI du BFF (un champ non annoté y est requis et non nul).
- Recherche : `SearchRequest`, `FilterRequest`, `SortRequest`, `PageRequest` → `SearchResponse<T>`
  (REST et bus), `@Searchable`, `FieldType`, `FilterOperator`. `SearchRequest.query` : saisie libre, coupée en mots
  normalisés (`TextQuery` : sans accents, minuscules) ; chaque mot doit être contenu dans au moins un champ
  `@Searchable(text = true)` (chaîne, stockée sous la forme `TextQuery.normalize`), dans n'importe quel ordre, sans
  score de pertinence ; une saisie sur une entité sans champ texte lève `NoTextFieldProblem`. `SearchRequest.of`
  construit une recherche sans saisie ; un adaptateur qui restreint la requête reçue garde sa saisie. `JpaSearchAdapter` prend un tri par défaut, appliqué
  quand la requête n'en demande aucun, paginée ou non ; un filtre d'égalité ou de liste sur un attribut enum convertit
  sa valeur par le `ConversionService` de Spring (`AttributeValues`), une valeur inconnue lève
  `SearchValidationProblems.InvalidValueProblem`.
- `QueryResponseTypes` : seule fabrique des `ResponseType` (`instanceOf`, `optionalInstanceOf`,
  `multipleInstancesOf`, `searchResponseOf`). `multipleInstancesOf` garde le type des
  éléments d'une liste, qu'Axon ne résout pas. Le bus gRPC relit le contenu d'une `SearchResponse` dans le type de
  `searchResponseOf` (`QueryCodec`) : l'appelant reçoit des records, jamais des maps.
- `SecurityHelper` (autoconfigure) : `getUserId()`, `getPrincipal()`… dans les contrôleurs
  seulement.

## Auto-configurations

| Classe | Propriété | Rôle |
|---|---|---|
| `ResourceServerAutoConfiguration` | `microservice.resource-server.enabled` | JWT (issuer + JWK) ; client M2M `server-client` et son `RestTemplate` (agent console) |
| `WebSocketAutoConfiguration` | `microservice.websocket.*` | STOMP/SockJS, JWT au `CONNECT`, heartbeats 10 s |
| `CorsAutoConfiguration`, `SwaggerAutoConfiguration`, `ActuatorAutoConfiguration`, `ExceptionAutoConfiguration` | `microservice.*.enabled` | CORS, OpenAPI, Actuator, handler RFC 7807 + intercepteurs Axon. `GlobalExceptionHandler` : un `BaseProblem` présent dans la chaîne de causes (levé directement, remonté par le bus, levé par une conversion de paramètre) répond au statut de sa catégorie ; un paramètre non convertible sans problème → 400 `invalid-request-parameter` ; un refus (4xx) se journalise en avertissement, une panne (5xx) en erreur |
| `WebConversionAutoConfiguration` | — | conversions des types du SDK dans les requêtes web (`LanguageConverter`) ; déclarée aussi pour les tranches `@WebMvcTest` (`AutoConfigureWebMvc.imports`) |
| `JMoleculesJacksonAutoConfiguration` | — | `JoutioJMoleculesModule` : value objects et identifiants à un attribut écrits et lus comme cet attribut (REST, bus, event store), y compris un attribut `@Nullable` lu depuis `null` ; remplace le module de jmolecules-jackson |
| `ObservabilityAutoConfiguration` + `ObservabilityEnvironmentPostProcessor` | `microservice.observability.*` | Prometheus, tags `application`/`environment`/`version`, logs JSON ECS, tracing OTLP (désactivé par défaut) |
| `AxonDistributed*AutoConfiguration` | `axon.kafka.*`, `axon.eventstore.*` (défauts du SDK) | transport Kafka, tracing et métriques Axon (bus, processors, segments réclamés, consumers Kafka de la source via `MeteredConsumerFactory`) |
| `CommandGatewayRetryAutoConfiguration` | `joutio.axon.command-bus.max-retries` (3), `.retry-backoff` (100 ms) | `CommandGateway` qui réessaie les conflits de séquence et les échecs de routage, jamais un refus métier |
| `AxonGrpcAutoConfiguration` | `joutio.axon.grpc.port` (8124), `.client-id` (`HOSTNAME`), `.membership-refresh` (30 s), `.capabilities-timeout` (3 s), `.capabilities-retention` (2 min), `.shutdown-grace` (10 s), `.query-timeout` (10 s), `.command-timeout` (10 s), `.load-factor` (100), `.keep-alive` (30 s) | serveur gRPC du pod (threads virtuels), membres et capacités des pairs relus à chaque intervalle et à chaque changement de découverte, JWT M2M `server-client` exigé ; bus de commandes `@Primary` (`distributedCommandBus`, `RoutingStrategy` sur `@TargetAggregateIdentifier` remplaçable) et bus de requêtes `@Primary` (`distributedQueryBus`) ; jauges `joutio.axon.grpc.members` et `joutio.axon.subscription.active`, timers `joutio.axon.grpc.command` et `joutio.axon.grpc.query` (histogrammes), compteur `joutio.axon.subscription.updates` ; membres dans l'instantané console et `GET /internal/console/members` (la console y lit les handlers de chaque application) |
| `NotifiedEventStoreAutoConfiguration` | `axon.eventstore.*` (`fetch-delay` 5 s, défaut du SDK) | event store embarqué `NotifiedEventStore` : `NOTIFY axon_events` dans la transaction qui enregistre des événements, `EventStoreNotificationListener` (`LISTEN` sur une connexion dédiée, hors pool) qui réveille la lecture de l'event store à chaque commit d'une autre réplique ; le publisher Kafka ne dépend plus de `fetch-delay` |
| `TrackingProcessorDefaultsAutoConfiguration` | `joutio.axon.event-availability-timeout` (15 s), `axon.eventhandling.tokenstore.claim-timeout` (30 s, défaut du SDK) | réglages communs de tous les tracking processors ; token initial en tête pour les groupes `@Saga` |
| `SegmentedProcessingGroupsAutoConfiguration` + `SegmentRebalancer` | `joutio.axon.processors.<groupe>.segments`, `joutio.axon.rebalance-interval` (30 s) | groupe global segmenté, un thread par segment ; répartition des segments entre répliques découvertes ; métriques `joutio.axon.rebalancer.*` |
| `AxonConsole*AutoConfiguration` | `joutio.axon.console.*`, `joutio.axon.dlq.*` | DLQ et nombre d'essais, état des processors, lag, claims, API interne, agent vers `joutio-console` |
| `AxonDistributedDeadlineAutoConfiguration` | `joutio.axon.deadline.threads` (4) | deadlines < 5 min en mémoire sur un pool de threads (Axon n'en prend qu'un), au-delà db-scheduler (`CombinedDeadlineManager`, qui ne lit jamais la portée : un agrégat peut poser une échéance dans son constructeur, Axon ne résout son identifiant qu'à l'enregistrement) ; timer `joutio.axon.deadline.delay{deadline}` (retard réel − prévu) |
| `AxonEventStoreErasureService` | — | effacement RGPD dans l'event store (payloads `bytea`, testé sur le vrai schéma) |
| `ByteaPostgreSQLDialect` | `spring.jpa.properties.hibernate.dialect` (défaut du SDK) | `@Lob byte[]` des entités Axon en `bytea` (schéma `V0`), pas en large objects |

Les défauts sont posés en priorité la plus basse. Un service ne redéclare **jamais**
`axon.axonserver.*`, `axon.kafka.*` ni les propriétés d'observabilité : il
écraserait le défaut. Seules les surcharges ciblées sont permises.

## Console d'exploitation

- **DLQ active par défaut** : un événement en échec est mis de côté au lieu de bloquer le segment.
  Sont exclus :
  - les sagas ;
  - les groupes de `joutio.axon.dlq.excluded-groups`.
- Chaque mise en DLQ compte l'essai dans les diagnostics de la lettre (`attempts`, `DeadLetterAttempts`).
- API interne `/internal/console/**`, jamais exposée par un ingress, protégée par un JWT M2M :
  - DLQ : lecture filtrée (cause, `enqueuedBefore`, `minAttempts`) avec contenu JSON et métadonnées, relance d'une
    séquence ou en masse (`POST /dlq/{groupe}/retry`), suppression, purge ;
  - pause/démarrage, reset de processor (à l'arrêt), split/merge, libération d'un segment tenu par le pod
    (`/segments/{id}/release`) ;
  - lecture de l'event store et des événements planifiés.
- Agent : `joutio.axon.console.enabled=true` pousse un instantané (`ConsoleSnapshot` v2) toutes les 30 s (`joutio.axon.console.interval`) vers
  `joutio-console` : processors, segments et leur lag, claims du token store (`TokenClaims`, `token_entry`), DLQ,
  membres du bus. `tokenOwner` est l'`owner` du pod dans `token_entry` (nœud par défaut d'Axon, `pid@hôte`).
- `ProcessorLagMonitor` : lag des segments tenus par le pod, toutes les 30 s, partition par partition
  (`TokenPositions` : offsets Kafka, index de l'event store) ; jauge `joutio.axon.console.processor.lag`.
- `MessageMetricsHandlerInterceptor` mesure aussi `joutio.axon.event.age` (publication → traitement, hors replay).
- Parité avec l'AxonIQ Platform : [console-axon](../../docs/ops/console-axon.md).

## Commandes

```bash
mvn install              # avant tout build de service (le .m2 local doit contenir le SDK)
mvn verify
```

Release par `lib-release.yml`. Une évolution du SDK suit la chaîne :
1. release du SDK ;
2. bump de `joutio-parent` dans **chaque** service ;
3. release des services.

## Pièges

- **Processing groups** : chaque classe de handlers déclare `@ProcessingGroup` (kebab-case), sinon
  le démarrage échoue. Un replay ciblé consiste à supprimer la ligne `token_entry` du groupe.
- **Partitions** : `Axon.Events` est déclaré à 1 partition (`joutio.axon.kafka.partitions`). Chaque
  segment lit toutes les partitions : en ajouter ne parallélise rien. Le parallélisme passe par
  `joutio.axon.processors` ([axon](../../docs/backend/axon.md#segments-et-répliques)).
- **Anneau de routage** : chaque émetteur calcule le pod d'un agrégat sur son propre anneau ; un membre y entre sous le
  nom qu'il annonce par `Capabilities`, et un pair illisible y reste sur ses dernières capacités. Ne jamais filtrer
  l'anneau du seul côté d'un émetteur : deux répliques traiteraient le même agrégat (verrouillé par
  `GrpcCommandBusTest`).
- **Configuration par nom d'un processor** : elle remplace entièrement le défaut. Toute
  configuration enregistrée par le SDK passe par `TrackingProcessorDefaults.apply`, sinon le groupe
  perd le timeout commun (et une saga son démarrage en tête de flux).
- **Segments** : ne jamais passer par `axon.eventhandling.processors.*`, qui rebrancherait le groupe
  sur l'event store local au lieu de Kafka.
- **Consumers éphémères d'Axon Kafka** : `StreamableKafkaMessageSource.createHeadToken()` et `createTokenAt()`
  d'Axon 4.12 ouvrent un consumer sans le fermer. Le SDK remplace le bean `streamableKafkaMessageSource` par
  `ClosingStreamableKafkaMessageSource`, qui les ferme. Sans lui, le moniteur de lag (tête lue toutes les 30 s) fuit
  un consumer par tour et par pod, jusqu'à l'`OutOfMemoryError` du scrape Prometheus (incident du 2026-12-03). La
  jauge `joutio_axon_kafka_consumers_open` doit rester stable au repos.
- **Queue du flux Kafka** : elle s'obtient par `createHeadToken()`. `createTailToken()` renvoie `null`,
  donc le début du topic : un nouveau pod rejouerait tout.
- **Découverte** :
  - en local, `spring.cloud.discovery.client.simple.instances` ;
  - en prod, Kubernetes (`SPRING_CLOUD_KUBERNETES_*`, RBAC), filtré sur
    `app.kubernetes.io/component=axon` ;
  - l'adresse du membre local doit correspondre à l'instance découverte : `server.address`,
    sinon IP du pod, sinon `localhost` (`LocalAddress`). Ne pas la déduire de la présence d'un `SimpleDiscoveryClient`.
- **Port gRPC** : un pair n'est membre du bus que si sa découverte annonce `port.grpc`. En prod, c'est le port nommé
  `grpc` (8124) du Service, publié par Spring Cloud Kubernetes ; en local, la métadonnée `[port.grpc]` de chaque
  instance de `joutio-local.yml`, égale au `joutio.axon.grpc.port` de l'`application-local.yml` du service (ports
  `1xxxx` = port HTTP + 10000). Un service ajouté sans ce port est invisible du bus.
- **Identité gRPC** : le pod se reconnaît parmi ses pairs par son adresse (`LocalAddress`) et se nomme `HOSTNAME`, sinon `<application>@<hôte>:<port>`. Ses pairs adoptent le nom qu'il renvoie
  par `Capabilities` : jamais deux noms pour un même pod.
- **Jeton M2M du bus gRPC** : le serveur n'accepte que le sujet du client `server-client` ; un jeton de joueur est
  refusé (`UNAUTHENTICATED`). En local, identity signe avec une clé éphémère : après son redémarrage, les jetons en
  cache des autres services sont refusés ; relancer toute la stack.
- `include-not-ready-addresses=true` : sans lui, un pod en démarrage n'est pas dans ses propres Endpoints, donc pas
  dans sa topologie, et ses commandes locales (seeder, saga) échouent en `No node known to accept command`.
- **Délai d'une commande** : un délai dépassé (`joutio.axon.grpc.command-timeout`) revient en
  `CommandExecutionException` causée par une `TimeoutException`, jamais réessayée : la commande a pu être traitée.
  Seul un pair injoignable (`CommandDispatchException`) est réessayé.
- **Event store notifié** : le bean `eventBus` d'Axon est remplacé par `NotifiedEventStore` (même réglages
  `axon.eventstore.*`). Ne pas déclarer d'autre `EventStore` dans un service : il perdrait le `NOTIFY`, et le publisher
  Kafka retomberait sur `fetch-delay` (5 s) pour les événements des autres répliques.
- **Boucles au repos** (publisher, réservations, membership, fetch Kafka, console) : défauts espacés pour la
  sobriété du cluster, voir [coût au repos](../../docs/backend/axon.md#coût-au-repos). Ne pas les resserrer sans mesure.
- Jauges et intercepteurs de métriques Axon : les enregistrer sur `ApplicationReadyEvent`, jamais
  pendant l'initialisation d'Axon (NPE, cycles de beans).
- Le bus gRPC n'est pas rétrocompatible : déployer tous les services de façon coordonnée. Un pod resté sur un SDK
  antérieur (commandes par axon-springcloud) n'envoie ni ne reçoit les commandes des pods à jour, et inversement.
- **Émission au commit** : `QueryUpdateEmitter.emit` dans un handler d'événement part au commit de l'unité de travail,
  après l'écriture de la projection. Émettre hors unité de travail envoie tout de suite, avant toute écriture.
- **Abonnement sur toutes les répliques** : un `subscriptionQuery` ouvre un flux vers chaque réplique capable et sur
  le segment local si le pod l'est. Un handler d'abonnement coûte donc une registration par réplique et par abonné ;
  l'émetteur garde 1 024 updates par abonné en attente de permis, au-delà l'abonnement échoue.
- **Abonnement distribué** : `DistributedSubscription` ne signale jamais son abonné (fin, échec) en tenant son propre
  verrou. L'abonné réagit (annule, rouvre) depuis d'autres threads, dont celui de la membership qui réconcilie les
  abonnements : un signal sous verrou a figé la topologie du BFF sur des pods disparus (incident du 2026-12-15,
  `DistributedSubscriptionTest`).
- **Reactor** : `joutio-axon-grpc` apporte `reactor-core` (optionnel dans `axon-messaging`), indispensable à
  `streamingQuery` et `subscriptionQuery`.
- Le fournisseur d'une requête l'exécute sur le bean `localSegment` (le `SimpleQueryBus` d'Axon) : les intercepteurs
  de handler enregistrés sur `distributedQueryBus` y sont délégués et s'appliquent aux requêtes venues des pairs.
- **jmolecules-jackson 0.34** (dé)sérialise l'attribut d'un value object sans contextualiser son (dé)sérialiseur : une
  `Map` enveloppée (`QuestionContents`, `TopicTeam`…) échoue (clé nulle). `JoutioJMoleculesModule` corrige les deux sens ;
  son auto-configuration retire le bean `jMoleculesModule`. Un attribut `@Nullable` (record) s'écrit `null` et se relit en value object (`LeaderboardPeriod.allTime()`), jamais en `null`. Un test de contrat JSON d'un service enregistre
  `JoutioJMoleculesModule`, jamais `JMoleculesModule`.
- Un compteur métier vit dans le module d'infrastructure du service, là où le fait est observé (projection ou saga
  avec `MeterRegistry`, ex. `ChallengeMetrics` de matchmaking). Jamais de Micrometer dans `domain/`.
- **Version de Spring Boot** : seule celle du parent `spring-boot-starter-parent` compte. Le `dependencyManagement`
  hérité prime sur un BOM importé : un import `spring-boot-dependencies` d'une autre version est ignoré (les services
  sont restés en 3.5.14 jusqu'au 2026-11-20). Spring Boot 3.5 n'ayant plus de patch, les correctifs de sécurité
  passent par les propriétés de version du parent (`tomcat.version`, `netty.version`…) et par le bloc des
  transitives corrigées de `joutio-parent`.
