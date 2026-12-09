# GitHub Workflows

This directory contains GitHub Actions workflows.

## Branch snapshots

`validation.yml` publishes the snapshot of `main` and of each maintenance
branch, such as `25.3-SNAPSHOT`, from the run that validates the commit. The
`snapshot-build` job builds the branch's own version in parallel with the
tests, into a local directory, because the build job's output is versioned
`999.99-SNAPSHOT`. The `snapshot-deploy` job uploads that directory once every
test job has passed. This happens for merge groups into `main` and for pushes
to a maintenance branch, but not for pull requests.

A snapshot repository serves the newest upload of a version, so the job only
publishes the commit at the head of its branch, which keeps an older run that
finishes late from moving the snapshot back. If newer commits are already on
the branch, they publish their own snapshot, unless only docs changed since. A
merge group is checked after it has been merged into `main`, and a group that
is not merged publishes nothing. Uploads for a branch run one at a time, and a
newer push to a maintenance branch does not cancel a validation run that is
already running, so an upload is never stopped halfway. When the credentials
below are not available to a run, the upload is skipped with a notice.

When a snapshot is not published because something failed, the
`snapshot-failure-notify` job posts a line with the failed jobs and a link to
the run to Slack, through the Slack app incoming webhook in the
`SLACK_SNAPSHOT_FAILURE_WEBHOOK` secret. Slack binds an incoming webhook to the
channel it was created for, so there is no separate channel setting. A failing merge group leaves `main` unchanged, so for it only a
failed upload is reported, or a snapshot build that fails while the validation
build passes. For a push to a maintenance branch any failed job is reported. Without the secret the job skips with a
notice.

It uses the same `SNAPSHOT_USERNAME`, `SNAPSHOT_PASSWORD` and
`MAVEN_SNAPSHOT_DEPLOY_URL` as the pull request snapshots below. Each
maintenance branch runs its own copy of `validation.yml`, so a branch only
publishes once these jobs have been backported to it.

## Pull request snapshots

`pr-snapshot.yml` builds and publishes a Flow snapshot for a single pull
request, so a change can be tried out from a Maven repository before it is
merged. It is opt-in per pull request: add the `snapshot build` label and the
build starts, and every commit pushed while the label is there republishes the
snapshot. Removing the label stops that.

The version comes from the branch name — everything up to the last slash is
dropped, so `fix/my-thing` on a `25.4-SNAPSHOT` branch publishes
`25.4.my-thing-SNAPSHOT`. That is the scheme the TeamCity feature branch
snapshot builds of the other Vaadin repositories use, so snapshots built from
equally named branches of two repositories resolve each other. The workflow
comments the version and a copy-pasteable `flow-bom` import on the pull
request, editing the same comment on every rebuild.

Dropping the prefix means the version is only as unique as the part of the
branch name after the last slash: `fix/npe` and `issues/npe` both publish
`25.4.npe-SNAPSHOT`, and the later build replaces the earlier one without
warning. Two snapshot builds running at once want two names that differ by
more than their prefix.

Publishing needs the credentials, and GitHub only hands secrets to pull
requests from a branch of this repository. That is also what limits who can
trigger a snapshot: pushing such a branch takes write access. Labeling a pull
request from a fork does nothing.

Configuration:

| Name | Kind | Purpose |
|---|---|---|
| `SNAPSHOT_USERNAME` | organization secret | User the snapshot is deployed as, here and by the branch snapshots, shared with the other builds that publish, so the account stays inventoried in one place. |
| `SNAPSHOT_PASSWORD` | organization secret | Its password or token. |
| `MAVEN_SNAPSHOT_DEPLOY_URL` | variable | Address the snapshot is uploaded to, which is the deploy endpoint of the repository rather than `MAVEN_SNAPSHOT_READ_URL` below: uploads go to the repository itself, resolving goes through the public address in front of it. Pointing this at the read address is refused with a 403. A variable rather than a secret, so the upload lines in the run log stay readable. |
| `MAVEN_SNAPSHOT_READ_URL` | variable (optional) | Address the pull request comment tells people to resolve from. Defaults to `https://maven.vaadin.com/vaadin-prereleases`, so only a repository publishing elsewhere has to set it. Public by nature - it is handed out in a comment. |

The `snapshot build` label has to exist in the repository for it to be
selectable.
