# Release obfuscation

ProGuard obfuscates the shipped taskmesh jars so the algorithm internals
(pressure engine and curve, change/overclock detectors, the lane/promotion
logic) ship as renamed, debug-stripped bytecode. It renames; it does not
encrypt. Method bodies on kept classes stay decompilable.

Obfuscation is **release-only**. The normal composite build
(`gradle build`, bench runs) is completely untouched and stays debuggable.

## What is kept (readable, names preserved)

Everything a consumer or a framework reaches by name, because ProGuard cannot
rewrite references that live outside the processed bytecode:

- `api.**`, `exception.**` — the public contract.
- `spi.**` — the SPI the consumer injects (`spi.max.pressure`, `spi.max.lane`,
  `spi.pressure`).
- `engine.TaskMeshEngine` — the engine entry interface.
- The seven `@AutoConfiguration` classes named in each module's
  `AutoConfiguration.imports` (a resource ProGuard cannot rewrite).
- `starter.TaskmeshProperties` and nested types — `@ConfigurationProperties`
  relaxed binding is reflective.
- `max.jpa.entity.**` and `max.jpa.repository.**` — Hibernate and Spring Data
  reflect on these.
- Enum constants across taskmesh — bound from yml and referenced in JPQL by name.

Everything else — `engine.impl`, `pressure`, `pressure.basic`, `standard`,
`premium`, `max.lane`, and the `max.*` promotion/ledger internals — is renamed.

Keep rules: `proguard/taskmesh-keep.pro`. One ProGuard pass runs over all
shipped modules at once, so renaming stays consistent across module boundaries.

## Release procedure

    # 1. taskmesh: obfuscate and publish to the local Maven repository
    cd <taskmesh>/source
    gradle -Pobfuscate clean publishToMavenLocal

    # 2. emgr: build against the obfuscated jars (composite include is dropped)
    cd <emgr>/source/backend
    gradle -Pobfuscate :emgr-main:bootJar

`clean` matters in step 1: the obfuscated classes replace the compiled classes
in place before each jar is built, so a release build must start from a clean
tree. The rename map is written to `build/obf/mapping.txt` — keep it with the
release to de-obfuscate a stack trace.

## Verification still owed (bench)

Spring and JPA lean heavily on reflection, so the keep list almost always needs
one round of tuning against a booting application: start `emgr-main` from the
obfuscated bootJar and watch for a bean-wiring, `@ConfigurationProperties`
binding, Hibernate entity, or Spring Data repository failure, then add the
missing `-keep`. Until that boot is confirmed, treat the keep rules as a first
cut, not final.
