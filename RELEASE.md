
Releasing
-----------

This section is relevant only for project maintainers.

Releases are published through the [Central Publisher Portal](https://central.sonatype.com). Make sure you have a server
setup in the file `~/.m2/settings.xml` like:

    <settings>
      <servers>
        <server>
          <id>central</id>
          <username>[your portal token username]</username>
          <password>[your portal token password]</password>
        </server>
      </servers>
    </settings>

You will also need a working GPG setup with a valid default signing key, the information for which has been publicly shared.

Before releasing, check that the [changelog](src/site/markdown/changelog.md) covers every change that users will notice.
Replace `_Not yet released_` under the version with the release date, such as `_Released 2026.12.29_`, and commit it. The
website is built from the release tag, so the date must be set before `release:prepare`.

Release this line with Java 17, which `mise.toml` selects. Check the Java version that `mvn -v` reports, then run:

    mvn release:prepare
    mvn release:perform

`release:prepare` runs the tests, then commits and tags the release in your local repository. It does not push anything.
`release:perform` builds that tag from your local repository and uploads it to the portal.

On the portal's [deployments page](https://central.sonatype.com/publishing/deployments), check that the upload passed
validation, then publish it.

Finally, push the release commits and tag:

    git push origin <branch> mongojack-<version>

To deploy the latest version of the website:

    git checkout <release tag you want to build the site for>
    mvn clean site-deploy
