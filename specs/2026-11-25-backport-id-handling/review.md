# Review walkthrough: match IDs literally on 4.x (4.11.2)

> **Do not publish before 4.11.2, 5.1.1 and 6.1.0 are all ready to release.**

## Executive summary

MongoJack could treat a document ID as part of the query. A caller who sent `{"$gt": ""}` instead of an ID could read,
change or delete a record without knowing its ID. IDs are now only ever treated as values. The MongoDB driver and Jackson
are newer, and the build can publish again. One uncommon annotation pattern is now read differently, which can remove a
stored value.

[Spec](spec.md) · [Plan](plan.md)

## Terms

- **Query syntax:** a value MongoDB reads as a condition. Here it means a document or map with a top-level key starting
  with `$`, such as `{"$gt": ""}` ("greater than an empty string"), or a regular expression.
- **`$eq`:** MongoDB's "equals" operator. What follows it is treated as data.
- **Central Publisher Portal:** the service that now publishes to Maven Central.

## Changes

### 1. IDs are matched as values

The core change. The changed lines are the same as in 6.1.0.

- [`createIdQuery`](../../src/main/java/org/mongojack/JacksonMongoCollection.java#L225-L242) sends a single ID through
  one helper. With several IDs it copies the list first, which fixes a call that always threw
  `UnsupportedOperationException`.
- [`matchIdLiterally`](../../src/main/java/org/mongojack/JacksonMongoCollection.java#L244-L260) returns a query that
  matches nothing for query syntax, and `{_id: {$eq: value}}` otherwise.
- [`createIdInQuery` and `requireLiteralIds`](../../src/main/java/org/mongojack/JacksonMongoCollection.java#L262-L299)
  throw `IllegalArgumentException` if any of several IDs is query syntax.

The same file has matching Javadoc changes on the by-ID methods.

### 2. Dependencies

- [pom.xml](../../pom.xml#L23): Jackson 2.15.2 to 2.18.12.
- [pom.xml](../../pom.xml#L34): MongoDB driver 4.11.1 to 4.11.5.

### 3. Build and publishing

- [pom.xml](../../pom.xml#L109-L132): the publishing service that shut down is replaced by the Central Publisher Portal,
  configured as on 5.x. The release plugin moves to 3.1.1. A release now pushes nothing, and builds from the local
  repository. The old snapshot repository setting is removed.
- [pom.xml](../../pom.xml#L70): Testcontainers 1.21.4, so that tests can connect to current Docker versions.
- [pom.xml](../../pom.xml#L549): JaCoCo (test coverage) 0.8.11, because the old version crashed the tests on Java 17. The
  [report setting](../../pom.xml#L608) matches.
- [RELEASE.md](../../RELEASE.md): the new release steps. Publish first, then push by hand.

### 4. Upgrade notes

- [MIGRATING.md](../../MIGRATING.md#L2-L55): the ID rules, the newer dependencies, the driver that is still affected by
  known vulnerabilities, and the Jackson reading change.

### 5. Tests

- [TestIdQueryHandling.java](../../src/test/java/org/mongojack/TestIdQueryHandling.java) is new. It tries
  [12 hostile values](../../src/test/java/org/mongojack/TestIdQueryHandling.java#L68-L83) against five kinds of
  collection, and checks ordinary ID types with every by-ID operation and `save`.
- [TestDBRefHandling.java](../../src/test/java/org/mongojack/TestDBRefHandling.java#L292-L315): hostile IDs in
  references.

### 6. The Java version is fixed

- [mise.toml](../../mise.toml) is new. It makes `mise`, a tool version manager, use Java 11 in this folder.
- [pom.xml](../../pom.xml#L139): the compiler's `release` setting replaces `source` and `target`. A newer JDK still
  produces Java 8 classes, and also refuses APIs added after Java 8.

## Verification

`mvn -B -ntp clean verify -Prelease -Dgpg.skip -Dmaven.javadoc.failOnError=true` passed on JDK 11.0.26 and 17.0.21, each
with 314 tests and no failures. The test reports confirm the Java version. Tests run against MongoDB 7.0 on Docker 29.9.3.
Before the change there were 276 tests.

| Requirement | Result |
|---|---|
| 1, 2. Hostile IDs | Tested on five collection kinds. A released 4.11.1 jar let hostile values reach data for all 11 ID types compared; this build for none |
| 3. Several IDs | Tested. Failed before the fix |
| 4. Ordinary IDs | Tested for 10 types. The comparison with 4.11.1 differs only in the fixed several-IDs call |
| 5. References | Tested for a stored regular expression and an operator ID built in code |
| 6. Documentation | Javadoc builds with errors enabled. **The wording needs your review** |
| 7, 9. Versions | The dependency tree shows Jackson 2.18.12 and driver 4.11.5 |
| 8. Tests and release build | Passed, as above |
| 10. Publishing | No old service settings remain. Publishing settings equal 5.x. The jar, sources and Javadoc are built. **Nothing was uploaded** |
| 11. Current Docker | Tests ran |
| 12. Java 8 | Compiles against the Java 8 API. Our classes, Jackson and the driver, apart from `bson-record-codec` (see below), are Java 8 or older. **Not run on a Java 8 runtime** |
| 15. Nothing pushed | Both settings exist in release plugin 3.1.1. **No release was run** |
| 16. Java version | `mise` selects 11.0.26. Builds on 11, 17 and 25 all give Java 8 classes (version 52) |

Requirements 13 and 14 apply to 5.x. In the new tests, 26 failed before the fix. The one hostile value that did not,
a document whose later key starts with `$`, is already read as plain data by MongoDB in a single-ID query.

**Stored data.** 19 model shapes were written with 4.11.1 and with this build. The documents match, including field order,
apart from generated IDs. One shape reads differently, described below.

## Where to look closely

- **Building on a JDK newer than 11** works, but tests then run on that JDK, not on 11. On 25 the compiler warns that
  Java 8 is obsolete, and the coverage tool logs errors for JDK classes it cannot read. Tests still pass.
- **A property can be lost.** A renamed property whose setter has `@JsonIgnore` is now read as null, and saving the object
  removes the stored value. This comes from Jackson, and was accepted. Both ways of keeping the value were tested.
- **Other Jackson differences** are possible in model shapes that were not compared.
- **The driver is still affected** by published vulnerabilities. Only 5.x drivers fix them.
- **OSGi users** now need Jackson 2.18 or later.
- **`bson-record-codec`**, a driver dependency for records, is built for Java 17. 4.11.1 shipped the same way.
- **Upserts.** An upsert with `createIdQuery(hostileValue)` now inserts a new document. The by-ID methods do not upsert.
- **A serializer on the ID property.** The several-IDs check runs before it is applied. Single IDs are still covered by
  `$eq`. This is from reading the code.
- **First release with these settings.** Publishing, signing, and releasing from a linked worktree are untried.

## Not included

- The reference cache limit and the other reference change from 6.1.0.
- Releases for older lines, and a move to driver 5.
- `save`, and filters that applications build themselves.
- A changelog entry, which maintainers write. It should repeat the driver and Jackson warnings.

## Before releasing

- The commits are on `backport-id-handling-4.x`. Compare them with `4.x`.
- Fetch from `origin` and confirm `4.x` has not moved. This work is based on a fetch from 2026-11-24.
- Merge `backport-id-handling-4.x` into `4.x`, and release from `4.x`.
- Follow the [release steps](plan.md#release-steps-for-the-maintainer) with JDK 11.
