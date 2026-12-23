## [0.9.0](https://github.com/joutio/joutio-sdk/compare/v0.8.1...v0.9.0) (2026-12-23)

### ⚠ BREAKING CHANGES

* AggregatePort moved to com.joutio.microservice.core.application.port;
EventEnvelope, IdResponse and ResponseEntityBuilder are gone.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
Claude-Session: https://claude.ai/code/session_01SY4koa9iWd37JKs7uutTNQ

### Features

* serve screens from services with typed search and web conversions ([67c6f22](https://github.com/joutio/joutio-sdk/commit/67c6f22e3c34aa5a21dd826219a71946341313fe))

## [0.8.1](https://github.com/joutio/joutio-sdk/compare/v0.8.0...v0.8.1) (2026-12-15)

### Bug Fixes

* **grpc:** signal a distributed subscription outside its lock ([90df04f](https://github.com/joutio/joutio-sdk/commit/90df04fa683fa7f9d4e1c70b876d6af81a026d6b))

## [0.8.0](https://github.com/joutio/joutio-sdk/compare/v0.7.0...v0.8.0) (2026-12-15)

### ⚠ BREAKING CHANGES

* **grpc:** axon-springcloud, the HTTP command bus (/command-capabilities),
axon.distributed.* defaults, TimedCommandBus (joutio.axon.command.transport),
the RestTemplate @Primary and RawJson/RawJsonResponseType are removed. All
services must be deployed together: an older pod cannot exchange commands with
an upgraded one.

### Features

* **grpc:** route commands over the gRPC bus and drop axon-springcloud ([4e2706a](https://github.com/joutio/joutio-sdk/commit/4e2706a22af5aef6738466ced979ff083c32ee86)), closes [BusSerializer#payloadJson](https://github.com/joutio/BusSerializer/issues/payloadJson) [Message#serializePayload](https://github.com/joutio/Message/issues/serializePayload)

## [0.7.0](https://github.com/joutio/joutio-sdk/compare/v0.6.0...v0.7.0) (2026-12-15)

### ⚠ BREAKING CHANGES

* **axon:** joutio.axon.instance-scoped-groups and joutio.axon.instance-id are gone.

### Features

* **axon:** remove instance-scoped processing groups ([49f1902](https://github.com/joutio/joutio-sdk/commit/49f1902bec187c4983335951c86b6a761ae5446c))

## [0.6.0](https://github.com/joutio/joutio-sdk/compare/v0.5.2...v0.6.0) (2026-12-14)

### Features

* **axon:** report deadline delay and command transport time ([a0a7732](https://github.com/joutio/joutio-sdk/commit/a0a773256ce35366292ca8133215bad48e6494ca))
* **grpc:** relay raw JSON query responses ([e6525ab](https://github.com/joutio/joutio-sdk/commit/e6525abc7270f3cfd99c6f82fe100b0458158e4e))

## [0.5.2](https://github.com/joutio/joutio-sdk/compare/v0.5.1...v0.5.2) (2026-12-10)

### Bug Fixes

* **grpc:** read the content of a search response back into its requested type ([0babdca](https://github.com/joutio/joutio-sdk/commit/0babdca576691efebb085870582bf673f5451ba5))

## [0.5.1](https://github.com/joutio/joutio-sdk/compare/v0.5.0...v0.5.1) (2026-12-10)

### Bug Fixes

* **jackson:** read a nullable single-value object back from null ([7158375](https://github.com/joutio/joutio-sdk/commit/7158375a44311aa45f12a0d5b24e84f9232b68ab))

## [0.5.0](https://github.com/joutio/joutio-sdk/compare/v0.4.2...v0.5.0) (2026-12-09)

### Features

* **architecture:** let aggregate command handlers receive an @AggregatePort ([a916bb5](https://github.com/joutio/joutio-sdk/commit/a916bb5095dc52095f4f228f41ca71e0d1eb3766))

## [0.4.2](https://github.com/joutio/joutio-sdk/compare/v0.4.1...v0.4.2) (2026-12-09)

### Bug Fixes

* **jackson:** contextualise the attribute of single-value value objects ([ee3eb45](https://github.com/joutio/joutio-sdk/commit/ee3eb4573867a8a35e6ac17890fe1d2731a02283))

## [0.4.1](https://github.com/joutio/joutio-sdk/compare/v0.4.0...v0.4.1) (2026-12-09)

### Bug Fixes

* **ddd:** exclude request and response records from the primary adapter rule ([71af3e2](https://github.com/joutio/joutio-sdk/commit/71af3e2f0ca73b3dd4d032dd3f3e99b28d6f6945))

## [0.4.0](https://github.com/joutio/joutio-sdk/compare/v0.3.0...v0.4.0) (2026-12-09)

### ⚠ BREAKING CHANGES

* **ddd:** enforce jMolecules stereotypes and value objects in the shared rules

### Features

* **ddd:** enforce jMolecules stereotypes and value objects in the shared rules ([d2d7b58](https://github.com/joutio/joutio-sdk/commit/d2d7b58992c65aaf0c13d448b4593551486592ed))

## [0.3.0](https://github.com/joutio/joutio-sdk/compare/v0.2.0...v0.3.0) (2026-12-09)

### ⚠ BREAKING CHANGES

* **ddd:** add jMolecules to the BOM and the shared ArchUnit rules

### Features

* **ddd:** add jMolecules to the BOM and the shared ArchUnit rules ([90231ce](https://github.com/joutio/joutio-sdk/commit/90231ce74a00c8500989af2c5b6924ad6cd027f2))

## [0.2.0](https://github.com/joutio/joutio-sdk/compare/v0.1.0...v0.2.0) (2026-12-03)

### ⚠ BREAKING CHANGES

* **axon:** joutio.axon.local-groups and
LocalProcessingGroupsAutoConfiguration are removed.

### Features

* **axon:** remove local processing groups ([859b38b](https://github.com/joutio/joutio-sdk/commit/859b38b79229efa2c9ea268109b7b9476f557c41))

## [0.1.0](https://github.com/joutio/joutio-sdk/compare/v0.0.3...v0.1.0) (2026-12-03)

### Features

* **axon:** wake event store readers on commit with Postgres LISTEN/NOTIFY ([e89fe17](https://github.com/joutio/joutio-sdk/commit/e89fe17fccdaf0d6c01fe1a76f4d63069661111f))

## [0.0.3](https://github.com/joutio/joutio-sdk/compare/v0.0.2...v0.0.3) (2026-12-03)

### Performance Improvements

* **axon:** space out idle background loops ([f575c90](https://github.com/joutio/joutio-sdk/commit/f575c90c479f61436244c0d9017454f10a20f6b0))

## [0.0.2](https://github.com/joutio/joutio-sdk/compare/v0.0.1...v0.0.2) (2026-12-03)

### Bug Fixes

* **axon:** close the consumers of Kafka head and time tokens ([2baa532](https://github.com/joutio/joutio-sdk/commit/2baa532bb87bb41d788e3d3dee48998cfdcd40d5))

## [0.0.1](https://github.com/joutio/joutio-sdk/compare/v0.0.0...v0.0.1) (2026-12-02)

### Bug Fixes

* first release ([cfbb358](https://github.com/joutio/joutio-sdk/commit/cfbb3585dc5ed9b025fafa7e2304e10db55adf38))
