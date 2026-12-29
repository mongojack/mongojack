Status: Implemented

# Match IDs literally and bound the reference cache

Release: 6.1.0

> **Do not publish before 6.1.0, 4.11.2 and 5.1.1 are all ready to release.** This describes unfixed vulnerabilities.
> Keep the branch local until then.

## Summary

Make by-ID operations treat an ID only as a value, never as query syntax. Limit how many collections
`DbReferenceManager` caches. Fix two related defects in the same code.

## Problem

The behaviors below were reproduced on `master` at `bb7c7864`, with driver 5.15.0 against MongoDB 7.0. The library
source is the same in 6.0.1.

### IDs can act as query syntax

`createIdQuery` places the supplied value directly in the query. It backs `findOneById`, `removeById`,
`replaceOneById` and `updateById`. MongoDB reads a document with `$` keys, or a regular expression, as a condition.

An application is exposed when it passes a value it does not control without fixing its type. For example, password
reset records use a secret token as the ID, and the request class declares `Object token`:

| Request token | `findOneById` returned |
|---|---|
| `"wrong"` | nothing |
| `{"$gt": ""}` | the first user's record |
| `{"$gt": "k3y-alice"}` | the next user's record |
| `{"$regex": "^k3y-b"}` | a record whose token starts with that text |

An attacker can therefore obtain a record without knowing its ID, step through records, or guess an ID a character at a
time. `removeById` deleted the matched record in the same cases, and `updateById` and `replaceOneById` build their
query the same way. `java.util.regex.Pattern` and `BsonRegularExpression` values also matched.

In `createIdInQuery`, a regular expression matched every document. The server rejected operator documents.

`save` builds its own ID query. The server rejected each hostile value tried, and no data changed.

IDs declared as `String` are not affected.

### The reference cache has no limit

`DbReferenceManager` keeps one collection object for every distinct database, collection and class it is asked for,
including ones that do not exist. 2,000 distinct references left 2,003 entries. In a local measurement with a small
class, each entry kept about 1.7 KB, so references with many different names can exhaust memory.

### Related defects

- `createIdQuery(id, ids...)` with more than one ID always throws `UnsupportedOperationException`.
- A registered collection is ignored for references that have no `$db`, even when it is in the default database.

## Goals and non-goals

Goals:

- By-ID operations match IDs only as values.
- The reference cache cannot grow without limit.
- Legitimate use keeps working.

Non-goals:

- Filters, updates and pipelines that the application builds itself, such as `Filters.eq("name", value)`.
- Changing `save`.
- A configurable cache limit, or eviction.
- Fixes for 5.x or earlier. A separate spec covers 4.11.2 and 5.1.1.
- Dependency changes.

## Requirements

### IDs

1. `findOneById`, `removeById`, `replaceOneById`, `updateById` and the single-ID form of `createIdQuery` match an ID by
   equality only, for every Java and BSON type. A hostile value such as those above matches nothing: no document is
   returned, changed or deleted, and MongoJack raises no error.
2. `createIdInQuery` throws `IllegalArgumentException`, before anything is sent to the server, if any element, once
   converted to BSON, is a regular expression or a document with a top-level key starting with `$`.
3. `createIdQuery(id, ids...)` matches every ID supplied, and applies requirement 2.
4. Legitimate IDs behave as before in the by-ID methods, `createIdInQuery` and `save` (insert and update). This covers
   `String`, `ObjectId`, `@ObjectId` on `String` and `byte[]`, numbers, UUIDs and embedded document IDs.
5. Both forms of `DbReferenceManager.fetch` follow these rules for IDs taken from stored references. A single fetch of a
   hostile ID finds nothing. A batch fetch containing one throws.

### Reference cache

6. A reference without `$db` is treated as pointing to the default database, including when matching registered
   collections.
7. The manager caches at most 1,000 collections that it created itself. Once full, further collections are created for
   each use and not cached. Nothing is evicted. Concurrent use may exceed the limit by a few entries.
8. Registered collections are always kept and do not count toward the limit.

### Documentation

9. Javadoc for the by-ID methods, `createIdQuery` and `createIdInQuery` describes the ID rules. `MIGRATING.md` describes
   each behavior change to the library below.

### Releasing

10. `mvn release:prepare` pushes nothing, and `mvn release:perform` builds the release from the local repository.
    `RELEASE.md` describes publishing and then pushing. Added and approved on 2026-11-25, so that a release does not
    reveal the fixes before they can be downloaded.

### Java version

11. `mise.toml` selects Java 17. The compiler's `release` setting is 17, so a build on a newer JDK produces classes that
    run on Java 17 and use no newer APIs. Requested by the maintainer on 2026-12-29.

## Compatibility

| Change | Who notices | Effect |
|---|---|---|
| IDs match by equality | Code that passes operators or patterns to by-ID methods | Single-ID calls match nothing. `createIdInQuery` and batch fetch throw |
| Form of the returned ID query | Code that inspects the `Bson` from `createIdQuery` | It may render differently |
| References without `$db` | Applications that registered a collection in the default database | The registered collection, with its mapper and view, is now used |
| Cache limit | Applications using more than 1,000 distinct referenced collections | Later ones are rebuilt on each use |
| Releases push nothing | Maintainers | Commits and tags are pushed by hand, after publishing |

- **Public API:** no additions or removals.
- **Stored data:** unchanged.
- **Dependencies:** none.

A throwaway prototype of requirements 1 and 3 passed the existing tests (272 run, 3 skipped, no failures).
Requirements 2 and 7 have not been prototyped. A new collection for an already used class took about 15 microseconds to
set up in a local measurement, so rebuilding beyond the limit should be minor beside a database query.

## Security

| Problem | Severity | Handling |
|---|---|---|
| IDs act as query syntax | High (CWE-943) | GitHub security advisory and CVE |
| Unlimited reference cache | Low | Fixed in the same release |

The changes add no new input paths. Applications remain responsible for filters they build from untrusted values.

Affected versions, checked during and after implementation:

| Releases | Evidence |
|---|---|
| 4.11.1, 5.1.0, 6.0.0 | Reproduced with the released jars: `$gt`, `$regex` and `Pattern` IDs each read and deleted a document |
| 6.0.1 | Reproduced on identical library source |
| Other releases from 4.5.1 | Source places the ID directly in the query |
| 3.0.3 | Reproduced on identical library source, built with driver 3.11.0 and Jackson 2.9.10.1. `BsonDocument` and `BsonRegularExpression` IDs reached data. Maps, documents and `Pattern` objects were rejected |
| Other releases from 3.0.0 to 4.5.0 | Source rejects maps, documents and `Pattern` objects, and passes BSON values. From 4.2.1, collections of BSON types such as `Document` skip that check. Not tested |
| 2.8.1, 2.10.1 | Reproduced with the released jars in `JacksonMongoCollection`, and in `JacksonDBCollection` when the ID is declared `Object`. One `removeById` call deleted every matching document. A `String` ID in `JacksonDBCollection` was not affected |
| Other releases from 2.0.0 to 2.10.0 | `JacksonDBCollection` builds the same query, and the ID handler files are identical in 2.0.0, 2.8.0 and 2.10.1. Not tested |

The advisory covers three ranges: `>= 2.0.0, < 4.11.2`, `>= 5.0.0, < 5.1.1` and `>= 6.0.0, < 6.1.0`, patched in
4.11.2, 5.1.1 and 6.1.0. The 2.0.0 release candidates and the earlier `mongo-jackson-mapper` project are outside it.
2.x and 3.x get no patch release of their own.

Workaround for users who cannot upgrade: declare IDs received from outside as a specific type, such as `String`, reject
structured values, and do not turn untrusted input into a BSON value used as an ID.

## Disclosure and release

1. Work stays on a local branch. The maintainer is the only reviewer.
2. Create a draft GitHub security advisory and request a CVE.
3. Check the affected version range before publishing the advisory.
4. Release 6.1.0 together with 4.11.2 and 5.1.1. Publish all three to Maven Central, then push.
5. Once all three are available, publish the advisory. This spec, the plan and the walkthrough become public with the
   code.

## Open questions

None. Decided on 2026-11-24: a hostile single ID matches nothing; the cache limit is fixed at 1,000 with no eviction;
the release is 6.1.0; 5.x is not patched; work stays local. Changed on 2026-11-25: 4.x and 5.x are patched too, in
4.11.2 and 5.1.1.
