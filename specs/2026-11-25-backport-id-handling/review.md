# Review walkthrough: match IDs literally on 5.x (5.1.1)

> **Do not publish before 4.11.2, 5.1.1 and 6.1.0 are all ready to release.**

## Executive summary

MongoJack could treat a document ID as part of the query. A caller who sent `{"$gt": ""}` instead of an ID could read,
change or delete a record without knowing its ID. IDs are now only ever treated as values. The MongoDB driver and Jackson
are newer. One uncommon annotation pattern is now read differently, which can remove a stored value.

[Spec](spec.md) · [Plan](plan.md)

## Terms

- **Query syntax:** a value MongoDB reads as a condition. Here it means a document or map with a top-level key starting
  with `$`, such as `{"$gt": ""}` ("greater than an empty string"), or a regular expression.
- **`$eq`:** MongoDB's "equals" operator. What follows it is treated as data.
- **Central Publisher Portal:** the service that now publishes to Maven Central.

## Changes

### 1. IDs are matched as values

The core change. The changed lines are the same as in 6.1.0.

- [`createIdQuery`](../../src/main/java/org/mongojack/JacksonMongoCollection.java#L226-L243) sends a single ID through
  one helper. With several IDs it copies the list first, which fixes a call that always threw
  `UnsupportedOperationException`.
- [`matchIdLiterally`](../../src/main/java/org/mongojack/JacksonMongoCollection.java#L245-L261) returns a query that
  matches nothing for query syntax, and `{_id: {$eq: value}}` otherwise.
- [`createIdInQuery` and `requireLiteralIds`](../../src/main/java/org/mongojack/JacksonMongoCollection.java#L263-L300)
  throw `IllegalArgumentException` if any of several IDs is query syntax.

The same file has matching Javadoc changes on the by-ID methods.

### 2. Dependencies

- [pom.xml](../../pom.xml#L23): Jackson 2.16.1 to 2.18.12.
- [pom.xml](../../pom.xml#L41): MongoDB driver 5.6.2 to 5.15.0.

### 3. Build and releasing

- [pom.xml](../../pom.xml#L124-L127): a release now pushes nothing, and builds from the local repository.
- [pom.xml](../../pom.xml#L559): JaCoCo (test coverage) 0.8.11, because the old version crashed the tests on Java 17. The
  [report setting](../../pom.xml#L618) matches.
- [RELEASE.md](../../RELEASE.md): replaces instructions for a service that has shut down. Publish first, then push by hand.

### 4. Upgrade notes

- [MIGRATING.md](../../MIGRATING.md#L2-L52): the ID rules, the newer dependencies and the Jackson reading change.

### 5. Tests

- [TestIdQueryHandling.java](../../src/test/java/org/mongojack/TestIdQueryHandling.java) is new. It tries
  [12 hostile values](../../src/test/java/org/mongojack/TestIdQueryHandling.java#L57-L72) against five kinds of
  collection, and checks ordinary ID types with every by-ID operation and `save`.
- [TestDBRefHandling.java](../../src/test/java/org/mongojack/TestDBRefHandling.java#L288-L311): hostile IDs in
  references.

### 6. The Java version is fixed

- [mise.toml](../../mise.toml) is new. It makes `mise`, a tool version manager, use Java 11 in this folder.
- [pom.xml](../../pom.xml#L145): the compiler's `release` setting replaces `source` and `target`. A newer JDK still
  produces Java 11 classes, and also refuses APIs added after Java 11.

## Verification

`mvn -B -ntp clean verify -Prelease -Dgpg.skip -Dmaven.javadoc.failOnError=true` passed on JDK 11.0.26 and 17.0.21, each
with 309 tests, no failures and 3 skipped. The test reports confirm the Java version. Tests run against MongoDB 7.0.
Before the change there were 271 tests.

| Requirement | Result |
|---|---|
| 1, 2. Hostile IDs | Tested on five collection kinds. A released 5.1.0 jar let hostile values reach data for all 11 ID types compared; this build for none |
| 3. Several IDs | Tested. Failed before the fix |
| 4. Ordinary IDs | Tested for 10 types. The comparison with 5.1.0 differs only in the fixed several-IDs call |
| 5. References | Tested for a stored regular expression and an operator ID built in code |
| 6. Documentation | Javadoc builds with errors enabled. **The wording needs your review** |
| 7, 13. Versions | The dependency tree shows Jackson 2.18.12 and driver 5.15.0 |
| 8. Tests and release build | Passed, as above |
| 14. Java 11 minimum | Our classes are Java 11 |
| 15. Nothing pushed | Both settings exist in release plugin 3.1.1. **No release was run** |
| 16. Java version | `mise` selects 11.0.26. Builds on 11, 17 and 25 all give Java 11 classes (version 55) |

Requirements 9 to 12 apply to 4.x. In the new tests, 26 failed before the fix. The one hostile value that did not,
a document whose later key starts with `$`, is already read as plain data by MongoDB in a single-ID query.

**Stored data.** 19 model shapes were written with 5.1.0 and with this build. The documents match, including field order,
apart from generated IDs. One shape reads differently, described below.

## Where to look closely

- **Building on a JDK newer than 11** works, but tests then run on that JDK, not on 11. On 25 the coverage tool logs
  errors for JDK classes it cannot read. Tests still pass.
- **A property can be lost.** A renamed property whose setter has `@JsonIgnore` is now read as null, and saving the object
  removes the stored value. This comes from Jackson, and was accepted. Both ways of keeping the value were tested.
- **Other Jackson differences** are possible in model shapes that were not compared.
- **The driver moves nine minor versions.** Only MongoJack's tests and the comparisons above exercised it.
- **OSGi users** now need Jackson 2.18 or later and driver 5.15 or later.
- **Upserts.** An upsert with `createIdQuery(hostileValue)` now inserts a new document. The by-ID methods do not upsert.
- **A serializer on the ID property.** The several-IDs check runs before it is applied. Single IDs are still covered by
  `$eq`. This is from reading the code.
- **First release with these settings.** Publishing, signing, and releasing from a linked worktree are untried.

## Not included

- The reference cache limit and the other reference change from 6.1.0.
- `save`, and filters that applications build themselves.
- A changelog entry, which maintainers write. It should repeat the Jackson warning.

## Before releasing

- The commits are on `backport-id-handling-5.x`. Compare them with `5.x`, which is at `22eceea0`.
- Fetch from `origin` and confirm nothing has been added to the 5.x line since the fetch on 2026-11-24.
- Merge `backport-id-handling-5.x` into `5.x`, and release from `5.x`. Pushing it moves `origin/5.x` forward without a
  forced push.
- Follow the [release steps](plan.md#release-steps-for-the-maintainer) with JDK 11.
