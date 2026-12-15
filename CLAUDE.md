# CLAUDE.md

## Versioning

Every PR merged into `master` that changes code bumps the project version in
`pom.xml` (the top-level `<version>`):

- At least the patch version, e.g. 0.6.0 → 0.6.1.
- A PR that adds a new feature bumps the minor version instead and resets the
  patch, e.g. 0.6.1 → 0.7.0.

Documentation and other PRs with no code change don't bump it.

Make the bump in the PR itself, and say so in its description. Check
`master`'s version just before merging, in case another PR has bumped it in
the meantime.

Releases are GitHub releases tagged with the bare version (e.g. `0.6.0`);
creating one runs the publish workflow, which attaches the built archives.
