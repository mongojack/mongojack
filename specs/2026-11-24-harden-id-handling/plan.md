# Implementation plan: match IDs literally and bound the reference cache

[Spec](spec.md) (approved 2026-11-24). Release 6.1.0. Plan approved 2026-11-24, with the single-ID revision.

## Approach

### Single ID (requirements 1 and 5)

`createIdQuery` has three places that return `Filters.eq("_id", value)`, which renders as `{_id: value}`. All three use
one helper that states equality explicitly:

```java
private static Bson matchIdLiterally(Object value) {
    return new Document("_id", new Document("$eq", value));
}
```

MongoDB treats whatever follows `$eq` as data. The by-ID methods and single `fetch` all go through `createIdQuery`.

**Revision (approved 2026-11-24).** `$eq` alone is not enough for `@ObjectId` classes. MongoJack's filter serialization
applies the ID's serializer to values nested under `$eq`, so a hostile value throws instead of matching nothing. The
helper therefore also converts the value first. If it is a regular expression, or a document with a top-level key
starting with `$`, the query is `{_id: {$in: []}}`, which matches nothing. Otherwise it is the `$eq` query above.

### Multiple IDs (requirements 2, 3 and 5)

`createIdInQuery` builds its `$in` filter as it does now. Before returning it, it renders the filter with the
collection's codec registry, the first step of serializing the query when it runs, and inspects each element of `$in`.
A serializer declared on the ID property is applied later, so its output is not inspected. It
throws `IllegalArgumentException` if an element is a regular expression, or a document with a top-level key starting
with `$`. The message names the rule and does not include the value.

The multi-ID form of `createIdQuery` copies its varargs into a new `ArrayList` before adding the first ID.

### Reference cache (requirements 6 to 8)

`DbReferenceManager` replaces its single map with two concurrent maps, one for registered collections and one for
collections it created.

- A key without a database is first rewritten to use the default database.
- Lookup checks registered, then created, then builds a collection.
- A built collection is kept with `putIfAbsent` only while the created map holds fewer than 1,000 entries.
- `registerCollection` adds to the registered map and removes the same key from the created map.

The limit is a private constant. Tests use the number from the spec.

### Alternatives rejected

| Alternative | Why not |
|---|---|
| Inspect single IDs and throw | The spec says hostile single IDs match nothing |
| Change filter serialization to leave `$eq` values alone | Changes how the application's own filters are serialized |
| Check `$in` elements by Java type before conversion | Misses values that only become hostile when converted, such as a custom serializer's output |
| Express multiple IDs as `$or` with `$eq` | Changes the query shape for every legitimate call |
| Return the rendered document from `createIdInQuery` | Changes what callers receive. The only gain is against a caller changing its own value afterwards |
| Eviction, or a configurable limit | Excluded by the spec |

## Changes

| File | Change |
|---|---|
| `src/main/java/org/mongojack/JacksonMongoCollection.java` | Helper, `createIdQuery`, `createIdInQuery` check, varargs copy, Javadoc |
| `src/main/java/org/mongojack/DbReferenceManager.java` | Two maps, default database, limit, Javadoc |
| `src/test/java/org/mongojack/TestIdQueryHandling.java` (new) | Requirements 1 to 4 |
| `src/test/java/org/mongojack/TestDBRefHandling.java` | Requirements 5 to 8 |
| `MIGRATING.md` | New section for 6.0.x to 6.1.0 |
| `pom.xml` | Requirement 10, added 2026-11-25: `pushChanges` off and `localCheckout` on for the release plugin |
| `RELEASE.md` | Requirement 10: Central Publisher Portal instructions, replacing the outdated ones, with publishing before pushing |
| `pom.xml` | Requirement 11, added 2026-12-29: the compiler's `release` setting replaces `source` and `target` |
| `mise.toml` (new) | Requirement 11: selects Java 17 |

No public API or dependency changes. The build changes are to releasing and to the Java version. The changelog is left to the maintainer.

## Test plan

Tests run against a real MongoDB through `MongoDBTestBase`, and use AssertJ.

"Hostile values" are: `$gt`, `$ne` and `$regex` as a `Map`, `Document` and `BsonDocument`; a document whose later key
starts with `$`; `Pattern`; and `BsonRegularExpression`. They are tried on collections of a class with a `String` ID, a
class with an `Object` ID, and `Document`, so that each path through `createIdQuery` is covered.

| Requirement | Test |
|---|---|
| 1 | Seed documents. For each hostile value: find returns `null`; remove, update and replace report no change; all documents are unchanged; nothing throws |
| 2 | `createIdInQuery` throws for each hostile value, alone and mixed with valid IDs. A document with `$` only in a nested key is accepted and matches nothing |
| 3 | Two and three IDs return exactly those documents. A hostile value in any position throws |
| 4 | For `String`, `ObjectId`, `@ObjectId` `String` and `byte[]`, `Integer`, `Long`, `Double`, `UUID`, an embedded class, and an ID with a custom serializer: find, update, replace, remove, `createIdInQuery`, and `save` insert and update |
| 5 | With a hostile `$id` stored, single fetch returns `null` and batch fetch throws. Valid references still resolve |
| 6 | With a collection registered in the default database, references with and without `$db` both use it |
| 7 | After 1,000 distinct collections, each is returned again as the same object. The next is a new object on every call, and fetching through it works |
| 8 | Registered collections are returned when the cache is full, including ones registered afterwards, and registering does not use up the limit. Registering replaces a collection created earlier |
| 9 | The CI command fails on Javadoc errors. The maintainer reviews the Javadoc and `MIGRATING.md` |
| 10 | Both parameters exist in release plugin 3.3.1, and the settings are in `pom.xml`. No release is run |
| 11 | Build on the Java version `mise.toml` selects, and on 25. Class version 61 in the jar both times |

## Tasks

- [x] Add a failing test for the multi-ID form of `createIdQuery`, then copy the varargs
- [x] Add failing tests for requirement 1 and tests for requirement 4, then add `matchIdLiterally`
- [x] Add failing tests for requirements 2 and 5, then add the `createIdInQuery` check
- [x] Add failing tests for requirements 6 to 8, then change `DbReferenceManager`
- [x] Write the Javadoc and the `MIGRATING.md` section
- [x] Run the CI command on Java 17, 21 and 25
- [x] Check which older releases are affected, for the advisory
- [x] Set the spec's status to `Implemented`
- [x] Write `review.md`
- [x] Turn off pushing during releases, update `RELEASE.md`, and rerun the CI command
- [x] Add `mise.toml`, set the compiler's `release`, and rerun the CI command

Pushing and opening a pull request wait for the maintainer, who follows the spec's disclosure and release steps.

## Risks

| Risk | Handling |
|---|---|
| MongoJack's filter serialization treats a value under `$eq` differently from a bare value | Requirement 4 tests, including embedded and custom serialized IDs |
| `createIdQuery` and `createIdInQuery` now serialize values when the query is built | A `UUID` with no representation set on the client then fails there instead of when the query runs. It fails either way today |
| Each ID query is serialized one extra time | Accepted; small beside the database call |
| A caller changes an ID object between the check and the query | Accepted; it requires the application's own code |
| Sharded clusters are not covered by tests | State this in the walkthrough |
| With the revision, an application that upserts using `createIdQuery` with a hostile value would insert a new document, where `$eq` alone would be rejected by the server | The by-ID methods do not upsert. State it in the Javadoc and walkthrough |
| The branch is pushed before the release is ready | Keep it local until the release is ready |

## Evidence so far

- A scratch prototype of the `$eq` change and the varargs copy passed the existing tests (272 run, 3 skipped).
- A scratch check of the `$in` rule rejected the map, document and regular expression cases tried, and allowed the
  ordinary ID types tried, on five kinds of collection. `UUID` needs a representation set on the client, as it does
  today.
- During implementation, a scratch copy with the revised single-ID design passed 295 tests.
- `Decimal128` IDs do not work before this change (`save` fails because the stored form differs), so they are not
  tested or changed.
