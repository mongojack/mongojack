[Spec](spec.md) (revision of 2026-11-25). Releases 4.11.2 and 5.1.1. Plan approved 2026-11-25. Added the same day, on the
maintainer's instruction: releases push nothing (requirement 15).

> **Do not publish before 4.11.2, 5.1.1 and 6.1.0 are all ready to release.** Keep the branches local.

# Implementation plan: backport literal ID matching to 4.x and 5.x

## Approach

- **Same fix as 6.1.0.** Apply only the `JacksonMongoCollection.java` part of commit `ad6b73d1`. It applies cleanly to
  both lines and compiles against the Java 8 API.
- **Two worktrees.** A worktree is a second checked-out folder of the same repository. Use `.worktrees/4.x` and
  `.worktrees/5.x`, excluded in `.git/info/exclude`. The current folder, with its uncommitted 6.1.0 spec changes, is
  left alone.
- **Branches.** Work on `4.x`, and on a new `5.x` at `22eceea0`. After the commits were made, the maintainer asked for
  them on separate branches: they are now on `backport-id-handling-4.x` and `backport-id-handling-5.x`, which have no
  upstream. `4.x` is back at `origin/4.x`, and `5.x` is at `22eceea0`.
- **Commits per branch**, so each can be reviewed alone: build and publishing; dependencies; fix, tests and upgrade
  notes; spec, plan and walkthrough.
- **Choose Java explicitly.** On this machine, running `mvn` after changing folders can pick a shim that silently uses
  JDK 25. Run Maven by its full path with `JAVA_HOME` set, and confirm the version recorded in the test reports.

Rejected:

- Cherry-picking `ad6b73d1`: it includes the reference cache change and tests written for Jackson 3.
- Matching the plugin versions on `master`: more change than testing and publishing need. 5.1.0 was released with the
  5.x publishing setup.
- JaCoCo 0.8.16, as on `master`: 0.8.11 is already downloaded, is what `master` moved to just after 6.0.0, and passed
  here on JDK 11 and 17.
- Adding AssertJ and JUnit Jupiter to 4.x: write its tests with the existing JUnit 4 and Hamcrest.

## Changes

### 4.x

| File | Change |
|---|---|
| `pom.xml` | Driver 4.11.5. `jackson-bom` 2.18.12. Testcontainers 1.21.4. JaCoCo 0.8.11 in both places. Replace `nexus-staging-maven-plugin` with `central-publishing-maven-plugin` 0.8.0 (server `central`). `maven-release-plugin` 3.1.1, with `pushChanges` off and `localCheckout` on. Remove the OSSRH snapshot repository. Compiler `release` 8 |
| `mise.toml` (new) | Java 11 |
| `RELEASE.md` | Central Publisher Portal instructions, including the [release steps](#release-steps-for-the-maintainer) below |
| `MIGRATING.md` | Section for 4.11.1 to 4.11.2: ID rules, newer driver and Jackson, the Jackson reading change, and that driver 4.11.5 has known vulnerabilities, so move to 5.1.1 or later |
| `JacksonMongoCollection.java` | ID fix and Javadoc |
| `TestIdQueryHandling.java` (new) | JUnit 4 version of the 6.1.0 test, using Java 8 APIs, with one nested class for hostile values and one for ordinary IDs. Author Ross Lodge |
| `TestDBRefHandling.java` | The two tests for hostile IDs in references |

### 5.x

| File | Change |
|---|---|
| `pom.xml` | Driver 5.15.0. `jackson-bom` 2.18.12. JaCoCo 0.8.11 in both places. `pushChanges` off and `localCheckout` on. Compiler `release` 11 |
| `mise.toml` (new) | Java 11 |
| `RELEASE.md` | Replace the outdated OSSRH instructions, as on 4.x |
| `MIGRATING.md` | Section for 5.1.0 to 5.1.1: ID rules, newer driver and Jackson, and the Jackson reading change |
| `JacksonMongoCollection.java` | ID fix and Javadoc |
| `TestIdQueryHandling.java` (new) | The 6.1.0 test, adapted to Jackson 2. Author Ross Lodge |
| `TestDBRefHandling.java` | The two tests for hostile IDs in references |

## Downloads

These are not on this machine. Approving the plan approves downloading them from Maven Central
(`repo.maven.apache.org`), about 4.8 MB, plus their small POM and parent POM files. Anything else needs a new request.

| Library | Files | Size |
|---|---|---|
| MongoDB driver 4.11.5 | `mongodb-driver-sync`, `mongodb-driver-core`, `bson`, `bson-record-codec` | 2.35 MB |
| Jackson 2.18.12 | `jackson-core`, `jackson-databind`, `jackson-annotations`, `jackson-datatype-jsr310` | 2.47 MB |

## Test plan

| Requirement | How it is checked |
|---|---|
| 1. Hostile single ID matches nothing | New test: 12 hostile values against five collection kinds, through every by-ID method |
| 2. `createIdInQuery` throws | New test: each value alone and mixed with a valid ID |
| 3. Several IDs | New test: two and three IDs match each one |
| 4. Legitimate IDs unchanged | New test: 10 ID types through every by-ID method, `createIdInQuery` and `save`. Rerun the earlier comparison with the released jar, which covers 11, adding an `Object` ID |
| 5. References | Two tests in `TestDBRefHandling`: stored regular expression and operator ID, single and batch |
| 6. Documentation | Javadoc builds with errors enabled. Maintainer reviews wording |
| 7. Jackson 2.18.12 | Dependency tree shows 2.18.12 for every Jackson artifact |
| 8. Tests and release build | `mvn -B -ntp clean verify -Prelease -Dgpg.skip -Dmaven.javadoc.failOnError=true` on JDK 11 and 17, on both lines |
| 9. Driver 4.11.5 | Dependency tree |
| 10. Central publishing | No `ossrh`, `nexus` or `oss.sonatype` text remains. The effective publishing settings match 5.x. The release build produces the jar, sources, Javadoc and POM. Nothing is uploaded |
| 11. Current Docker | The tests run here, on Docker 29.9.3 |
| 12. Java 8 | The compiler's `release` setting is 8. Class version 52 in our jar and in the classes of the dependencies this change updates, ignoring `module-info` and multi-release folders. `bson-record-codec` is built for Java 17, as in 4.11.1, and is only used for records |
| 13. Driver 5.15.0 | Dependency tree |
| 14. Java 11 minimum | Class version 55 in our jar |
| 15. Nothing pushed | The release plugin's parameters exist in version 3.1.1, and the settings are in each `pom.xml`. No release is run |
| 16. Java version | Build on the Java version `mise.toml` selects, and on 25. The class versions match both times |

The new tests are run before the fix and must fail.

**Stored data check (not a numbered requirement).** A throwaway program, outside the repository, writes a set of model
shapes with the released 4.11.1 and 5.1.0 jars, then with the new builds. Shapes: fields, getters and setters, annotated
and `@ConstructorProperties` constructors, ignored and read-only properties, a naming strategy, embedded-document IDs,
and records on JDK 17. It compares the stored documents, including field order, and reads old documents with the new
build. Any difference is reported before going further.

## Tasks

- [ ] Fetch once, and confirm `origin/4.x` and `origin/5.x` have not changed (declined; still to be checked)
- [x] Create the worktrees and the `5.x` branch
- [x] 4.x: Testcontainers, JaCoCo and publishing changes. Run the existing tests
- [x] 5.x: JaCoCo change. Run the existing tests
- [x] Download and apply the driver and Jackson updates. Run the existing tests on both
- [x] Run the stored data check (one difference, below; accepted)
- [x] Turn off pushing during releases on all three lines
- [x] Add the new tests on both. Confirm they fail
- [x] Apply the fix on both. Confirm all tests pass
- [x] Write `MIGRATING.md` and `RELEASE.md` changes
- [x] Verify every requirement on JDK 11 and 17
- [x] Write a `review.md` for each branch, and set the spec to `Implemented`
- [x] Add `mise.toml` and set the compiler's `release` on both, and rebuild

Commits are made only when the maintainer asks. Nothing is pushed or deployed.

## Stored data check result

Run on 2026-11-25 with 19 model shapes on both lines. What is written is the same, including field order, apart from
generated IDs. One thing reads differently:

- **Shape:** a property whose setter has `@JsonIgnore` and whose getter renames it with `@JsonProperty`.
- **Before:** the stored value was read into the object. **Now:** the property is read as null.
- **Effect:** loading such a document and saving it back removes the stored value.
- **Cause:** Jackson 2.15.2, 2.16.1 and 2.17.2 read the value; 2.18.12 does not. This matches the description of
  Jackson's fix for CVE-2026-54516. Version 2.18.11 was not tried.

## Release steps for the maintainer

All three lines are set so that a release pushes nothing, which would otherwise reveal the fix before it can be
downloaded. For each line:

1. Merge the work into the release branch, and check that branch out: `backport-id-handling-4.x` into `4.x`,
   `backport-id-handling-5.x` into `5.x`, and `harden-id-handling` into `master`.
2. Confirm `mvn -v` shows the right Java: 11 for 4.x and 5.x, 17 for 6.x.
3. `mvn release:prepare`
4. `mvn release:perform`. This uploads to the Central Portal, where it waits.
5. When all three uploads are validated, publish them together in the portal.
6. Push `4.x`, `5.x`, `master` and the tags, then publish the advisory.

These steps have not been tried. The 4.x and 5.x worktrees are linked folders, which `release:perform` has not been
tried from.

The Jackson reading change in the [stored data check](#stored-data-check-result) was accepted on 2026-11-25, to be
documented in `MIGRATING.md`.

## Risks

- **Jackson changes how a user's class maps.** The stored data check covers common shapes only.
- **Driver jump on 5.x.** Nine minor versions. Only MongoJack's tests exercise it.
- **Publishing is untested** until the first real upload. Signing is skipped in verification.
- **Java 8 is checked by compiling only.** No Java 8 runtime is installed.
- **JDK 25 may not build these lines**, because JaCoCo 0.8.11 predates it. Not tried. Releases use JDK 11.
- **Accidental push.** Once the work is merged into `4.x` or `master`, which have upstreams, a plain `git push` on
  that branch would publish the fix.
