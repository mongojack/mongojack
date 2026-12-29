# Review walkthrough: match IDs literally and bound the reference cache

> **Do not publish before 6.1.0, 4.11.2 and 5.1.1 are all ready to release.**

## Executive summary

MongoJack could treat a document ID as part of the query. A caller who sent `{"$gt": ""}` instead of an ID could read,
change or delete a record without knowing its ID. IDs are now only ever treated as values. The cache of collections used
to follow references now has a limit, and two related bugs are fixed. Applications that relied on passing conditions as
IDs must write those filters themselves.

[Spec](spec.md) · [Plan](plan.md)

## Terms

- **Query syntax:** a value MongoDB reads as a condition. Here it means a document or map with a top-level key starting
  with `$`, such as `{"$gt": ""}` ("greater than an empty string"), or a regular expression.
- **`$eq`:** MongoDB's "equals" operator. What follows it is treated as data.
- **`DBRef`:** a stored pointer to a document: a collection name, an ID and optionally a database name.

## Changes

### 1. A single ID is matched as a value

The core change. It affects `findOneById`, `removeById`, `replaceOneById`, `updateById` and fetching one reference,
which all build their query here.

- [`createIdQuery`](../../src/main/java/org/mongojack/JacksonMongoCollection.java#L226-L243) now sends every single ID
  through one helper.
- [`matchIdLiterally`](../../src/main/java/org/mongojack/JacksonMongoCollection.java#L245-L256) converts the value as it
  will be stored. If the result is query syntax, it returns a query that matches nothing. Otherwise it returns
  `{_id: {$eq: value}}`.
- [`isQuerySyntax`](../../src/main/java/org/mongojack/JacksonMongoCollection.java#L258-L261) is the rule shared with
  change 2.

Why both a check and `$eq`? `$eq` alone failed for classes with an `@ObjectId` ID. MongoJack applies the ID's serializer
to the value inside `$eq`, and that serializer throws on a value such as `{"$gt": ""}`. The check answers those first.
`$eq` still protects everything else. This revision to the plan was approved during implementation.

### 2. Several IDs are checked, and a crash is fixed

- [`createIdInQuery`](../../src/main/java/org/mongojack/JacksonMongoCollection.java#L263-L292) builds the query as
  before, then checks it.
- [`requireLiteralIds`](../../src/main/java/org/mongojack/JacksonMongoCollection.java#L294-L300) throws
  `IllegalArgumentException` if any ID is query syntax. MongoDB's "in this list" operator cannot say "equals" for each
  item, so refusing is the safe choice. The message does not repeat the value.
- [`createIdQuery` with several IDs](../../src/main/java/org/mongojack/JacksonMongoCollection.java#L240-L242) always
  threw `UnsupportedOperationException`, because it added to a fixed-size list. It now copies the list first.

### 3. The reference cache has a limit

- [Fields](../../src/main/java/org/mongojack/DbReferenceManager.java#L19-L26): registered collections and collections the
  manager created are now stored separately.
- [`getReferenceCollection`](../../src/main/java/org/mongojack/DbReferenceManager.java#L69-L96) first fills in the
  default database when a reference names none. It then looks for a registered collection, then a cached one, and
  otherwise creates one. Filling in the database fixes a bug where a registered collection was ignored.
- [`createAndCache`](../../src/main/java/org/mongojack/DbReferenceManager.java#L98-L113) keeps at most 1,000 created
  collections. After that, new ones work but are not kept. Nothing is evicted.
- [`registerCollection`](../../src/main/java/org/mongojack/DbReferenceManager.java#L189-L200) also removes an earlier
  created collection for the same target.
- The [`fetch` methods](../../src/main/java/org/mongojack/DbReferenceManager.java#L115-L187) changed only in their
  Javadoc. They get the ID rules from changes 1 and 2.

### 4. Tests

- [TestIdQueryHandling.java](../../src/test/java/org/mongojack/TestIdQueryHandling.java) is new. It tries
  [12 hostile values](../../src/test/java/org/mongojack/TestIdQueryHandling.java#L57-L72) against five kinds of
  collection, and checks that ordinary ID types still work with every by-ID operation and `save`.
- [TestDBRefHandling.java](../../src/test/java/org/mongojack/TestDBRefHandling.java#L290-L379) adds tests for hostile
  IDs in references and for the cache.

### 5. Upgrade notes

- [MIGRATING.md](../../MIGRATING.md#L2-L30) has a new section for 6.0.x to 6.1.0 describing each change in behavior.

### 6. A release no longer pushes

By default, Maven's release step pushes to GitHub before anything can be downloaded, which would reveal these fixes.

- [pom.xml](../../pom.xml#L108-L111): `pushChanges` is off, so `release:prepare` only commits and tags locally.
  `localCheckout` is on, so `release:perform` builds that local tag.
- [RELEASE.md](../../RELEASE.md): describes publishing in the Central Publisher Portal, then pushing by hand. It
  replaces instructions for a publishing service that has shut down.

### 7. The Java version is fixed

- [mise.toml](../../mise.toml) is new. It makes `mise`, a tool version manager, use Java 17 in this folder.
- [pom.xml](../../pom.xml#L129): the compiler's `release` setting replaces `source` and `target`. A newer JDK still
  produces Java 17 classes, and now also refuses APIs added after Java 17.

## Verification

`mvn -B -ntp clean verify -Prelease -Dgpg.skip -Dmaven.javadoc.failOnError=true` passed on Java 17, 21 and 25, each with
315 tests, no failures and 3 skipped. Before the change there were 272 tests. Tests run against MongoDB 7.0.

| Requirement | Result |
|---|---|
| 1. A hostile single ID matches nothing | Tested on all five collection kinds |
| 2. Hostile multiple IDs throw | Tested, including a `$` key nested deeper, which is accepted as data |
| 3. Several IDs match each one | Tested |
| 4. Ordinary IDs keep working | Tested for `String`, `ObjectId`, `@ObjectId` text and bytes, `Integer`, `Long`, `Double`, `UUID`, embedded and custom-serialized IDs |
| 5. References follow the same rules | Tested for a stored regular expression and an operator ID built in code |
| 6. References without a database use the registration | Tested |
| 7. Cache limit | Tested at 1,000 and beyond |
| 8. Registered collections are kept | Tested |
| 9. Documentation | Javadoc builds with errors enabled. **The wording needs your review** |
| 10. Releases push nothing | Both settings are parameters of release plugin 3.3.1 |
| 11. Java version | `mise` selects 17.0.21. Builds on 17 and 25 both give Java 17 classes (version 61) |

The new tests for the fixes failed before each fix. Some cache tests already passed, because they protect behavior that
existed.

Not tested: sharded clusters, MongoDB versions other than 7.0, and concurrent use of the cache.

## Where to look closely

- **Upserts.** An application that upserts with `createIdQuery(hostileValue)` now inserts a new document, because the
  query matches nothing. The by-ID methods do not upsert.
- **A serializer on the ID property.** The multiple-ID check runs before such a serializer is applied. If an
  application's own serializer turned an ordinary value into query syntax, the check would not see it. Single IDs are
  still covered by `$eq`. This is from reading the code, not from a test.
- **Query shape.** Code that inspects the result of `createIdQuery` sees a different document.
- **`UUID` without a client representation.** The error now appears when the query is built, not when it runs.
- **Cache limit under concurrency.** It can be exceeded by a few entries.
- **`Decimal128` IDs.** `save` already failed for them before this change, so they are neither tested nor changed.
- **First release with the new settings.** It is untried. Remember to push afterwards.

## Not included

- Filters that applications build themselves, such as `Filters.eq("name", value)`.
- `save`. In a check against MongoDB 7.0, the server rejected hostile values and no data changed.
- 5.x and earlier. A separate spec covers 4.11.2 and 5.1.1.
- A changelog entry, which maintainers write.

## Before merging

- Follow the disclosure and release steps in the [spec](spec.md#disclosure-and-release) before pushing.
