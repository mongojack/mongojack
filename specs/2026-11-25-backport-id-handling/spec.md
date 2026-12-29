Status: Implemented

Approved on 2026-11-25, then revised during planning: Jackson 2.18.12 instead of 2.18.11 (requirement 7), and corrected
evidence. The revision was approved with the plan. Also approved on 2026-11-25, during implementation: keeping Jackson
2.18.12 despite one change in how it reads objects, and requirement 15.

# Backport literal ID matching to 4.x and 5.x

Releases: 4.11.2 and 5.1.1

> **Do not publish before 4.11.2, 5.1.1 and 6.1.0 are all ready to release.** This describes an unfixed vulnerability.
> Keep the branches local.

## Summary

Make by-ID operations on the 4.x and 5.x lines treat an ID only as a value, as 6.1.0 does. Update each line's MongoDB
driver and Jackson, and change its build only as far as testing and publishing require.

## Problem

### IDs can act as query syntax

In 4.11.1 and 5.1.0, `createIdQuery` places the supplied value directly in the query. It backs `findOneById`,
`removeById`, `replaceOneById` and `updateById`. An application is exposed when it passes a value it does not control
without fixing its type. A caller who then sends a value such as `{"$gt": ""}`, or a regular expression, instead of an
ID can read, change or delete a record without knowing its ID.

`createIdQuery(id, ids...)` with more than one ID also always throws `UnsupportedOperationException`.

### Old dependencies

4.11.1 uses driver 4.11.1 and Jackson 2.15.2. 5.1.0 uses driver 5.6.2 and Jackson 2.16.1. All have published
vulnerabilities (see [Security](#security)).

### The 4.x line cannot be released as it is

- It publishes through Sonatype's OSSRH service, which
  [shut down on June 30, 2025](https://central.sonatype.org/pages/ossrh-eol/).
- Its tests cannot connect to current Docker versions, because of Testcontainers 1.19.7.

## Goals and non-goals

Goals:

- 4.11.2 and 5.1.1 match IDs only as values.
- Each line uses the newest driver of its major version, and Jackson 2.18.12.
- Each line can be tested and published.
- Legitimate use keeps working.

Non-goals:

- Releases for 4.8.x, 4.5.x, 4.2.x, 4.0.x, 3.x or 2.x.
- Moving 4.x to driver 5.
- Limiting the reference cache, or the other `DbReferenceManager` change in 6.1.0.
- Dependency or plugin updates that testing, publishing and the requirements do not require.
- Adding GitHub Actions to these branches.
- Changing `save`, or filters that applications build themselves.

## Requirements

### Both lines

1. `findOneById`, `removeById`, `replaceOneById`, `updateById` and the single-ID form of `createIdQuery` match an ID by
   equality only. A value that, once converted to BSON, is a regular expression or a document with a top-level key
   starting with `$` matches nothing: no document is returned, changed or deleted, and MongoJack raises no error. Values
   that a line already rejects with an error may keep doing so.
2. `createIdInQuery` throws `IllegalArgumentException`, before anything is sent to the server, if any element is such a
   value.
3. `createIdQuery(id, ids...)` matches every ID supplied, and applies requirement 2.
4. Legitimate IDs behave as before in the by-ID methods, `createIdInQuery` and `save`. This covers `String`, `ObjectId`,
   `@ObjectId` on `String` and `byte[]`, numbers, UUIDs, embedded documents and custom-serialized IDs.
5. Both forms of `DbReferenceManager.fetch` follow these rules for IDs taken from stored references.
6. Javadoc for the by-ID methods, `createIdQuery` and `createIdInQuery` describes the ID rules. `MIGRATING.md` on each
   branch describes each behavior change.
7. Jackson is 2.18.12.
8. All tests, and the release-profile build, pass on JDK 11 and 17.

### 4.x

9. The MongoDB driver is 4.11.5.
10. The release publishes through the Central Publisher Portal, configured as on 5.x. No OSSRH configuration remains.
11. Tests run against current Docker versions.
12. The library still supports Java 8: its classes target Java 8 and use no newer APIs.

### 5.x

13. The MongoDB driver is 5.15.0.
14. The minimum Java version stays 11.

### Releasing, both lines

15. `mvn release:prepare` pushes nothing, and `mvn release:perform` builds the release from the local repository.
    `RELEASE.md` describes publishing and then pushing.

### Java version, both lines

16. `mise.toml` selects Java 11. The compiler's `release` setting is 8 on 4.x and 11 on 5.x, so a build on a newer JDK
    produces classes for that version and uses no newer APIs. Requested by the maintainer on 2026-12-29.

## Compatibility

| Change | Who notices | Effect |
|---|---|---|
| IDs match by equality | Code that passes operators or patterns to by-ID methods | Single-ID calls match nothing. `createIdInQuery` and batch fetch throw |
| Form of the returned ID query | Code that inspects the `Bson` from `createIdQuery` | It may render differently |
| Driver 4.11.1 to 4.11.5 | 4.x users | A patch update |
| Driver 5.6.2 to 5.15.0 | 5.x users | Nine minor versions. The OSGi bundle requires the newer driver |
| Jackson to 2.18.12 | Users of both lines | Two or three minor versions. The OSGi bundle may require the newer Jackson |
| Jackson reads one pattern differently | Classes with a renamed property whose setter has `@JsonIgnore` | The property is read as null, and saving the object removes the stored value. To keep reading it, remove `@JsonIgnore` from the setter, or replace it with `@JsonProperty` and the same name |
| Releases push nothing | Maintainers | Commits and tags are pushed by hand, after publishing |

- **Public API:** no additions or removals.
- **Stored data:** MongoJack's format is not meant to change. Jackson's release notes list changes to how properties and
  constructors are detected (2.18), and to property order in some classes (2.16). Some model classes could therefore map
  differently, and the order of fields matters when an embedded document is an ID. A comparison of 19 model shapes found
  the same documents written, and the one reading difference in the table above.
- **MongoDB servers:** 6.0.1 made the same 5.6.2 to 5.15.0 update, and the minimum server version stayed 4.2. 4.x is to
  be checked during planning.

## Security

### The ID problem

High severity (CWE-943), covered by the same advisory as 6.1.0. Both lines accept maps, documents, `Pattern` objects and
BSON values as query syntax.

### Driver vulnerabilities

Affected ranges are from the CVE records, read on 2026-11-25. None of them lists a fixed 4.x version.

| CVE | Issue | Fixed in | 4.11.5 | 5.15.0 |
|---|---|---|---|---|
| [CVE-2026-129932](https://cveawg.mitre.org/api/cve/CVE-2026-129932) | A forged DNS record can redirect a connection | 5.13.0 | Affected | Fixed |
| [CVE-2026-129933](https://cveawg.mitre.org/api/cve/CVE-2026-129933) | Null characters in SASL PLAIN credentials | 5.15.0 | Affected | Fixed |
| [CVE-2026-88033](https://cveawg.mitre.org/api/cve/CVE-2026-88033) | Query injection through GridFS file IDs | 5.11.1 | Affected | Fixed |
| [CVE-2026-88032](https://cveawg.mitre.org/api/cve/CVE-2026-88032) | Crash with reactive client-side encryption | 5.11.1 | Affected | Fixed |
| [CVE-2026-18710](https://cveawg.mitre.org/api/cve/CVE-2026-18710) | Proxy credentials written to logs | 5.9.2 | Affected | Fixed |

**4.11.2 will still depend on a driver with these vulnerabilities.** Its release notes should say so, and recommend
moving to 5.1.1 or later.

### Jackson vulnerabilities

On 2026-11-25, [OSV](https://osv.dev) listed 12 advisories (5 high) for `jackson-databind` 2.15.2 and 2.16.1, and 3
(2 high) for `jackson-core`. It listed none for 2.18.11, but its list is incomplete:
[CVE-2026-110879](https://cveawg.mitre.org/api/cve/CVE-2026-110879) (critical, 9.8) gives 2.10.0 up to, not including,
2.18.12 as affected. It lets input choose a class to create, past the check meant to prevent that. 2.18.12, the newest
2.18 release, fixes it, and its release notes also list a fix for CVE-2026-54516. The Jackson 3.3.0 used by 6.x is
outside the affected ranges in the record.

## Evidence so far

On throwaway copies of `origin/4.x` and tag `mongojack-5.1.0`, with their current drivers and Jackson:

- The 6.1.0 ID change applied without conflicts. Across 11 ID types it stopped all 12 hostile values tried, and ordinary
  results matched the unchanged code.
- The release-profile build, with tests, passed on JDK 11: 276 tests on 4.x (after updating Testcontainers to 1.21.4)
  and 271 on 5.x with 3 skipped.
- On JDK 17 the test JVM crashed on both, because of JaCoCo 0.8.2. With JaCoCo 0.8.11, both builds passed on JDK 11
  and 17.
- The 4.x classes compile against the Java 8 API.

An earlier version of this section said the release-profile build passed on JDK 11 and 17 as it was. Those runs actually
used JDK 25 and skipped the tests.

Implementation has since tested driver 4.11.5, driver 5.15.0 and Jackson 2.18.12. Each branch's `review.md` has the
results. Publishing has not been tried.

## Disclosure and release

1. Work stays on local branches, which the maintainer merges before releasing:

   | Work branch | Starts at | Merges into |
   |---|---|---|
   | `backport-id-handling-4.x` | `origin/4.x` (`e33b84a2`) | `4.x` |
   | `backport-id-handling-5.x` | `22eceea0` | `5.x`, fast-forwarded locally from `bffde7c0` to `22eceea0` |

   `22eceea0` follows tag `mongojack-5.1.0`, differs from it only in `pom.xml`, and is already versioned 5.1.1-SNAPSHOT.
   Both starting points come from a fetch on 2026-11-24 and need checking before release. The maintainer is the only
   reviewer.
2. Release 6.1.0, 4.11.2 and 5.1.1 together. Publishing any one fix reveals the problem, so push only after all three
   are published. Releases for both old lines are built with JDK 11, as 4.11.1 and 5.1.0 were.
3. The advisory lists three ranges:

   | Affected | Patched |
   |---|---|
   | `>= 2.0.0, < 4.11.2` | 4.11.2 |
   | `>= 5.0.0, < 5.1.1` | 5.1.1 |
   | `>= 6.0.0, < 6.1.0` | 6.1.0 |

4. Once all three are on Maven Central, publish the advisory.

## Open questions

None. Decided on 2026-11-25: 4.x uses driver 4.11.5 and says it is still affected; both lines move to Jackson 2.18.12
(first decided as 2.18.11); the versions are 4.11.2 and 5.1.1; the reference cache is left out; the 5.x work uses the
`5.x` branch. Changed after implementation: the commits for both lines are on separate work branches, to be merged into
`4.x` and `5.x`.
