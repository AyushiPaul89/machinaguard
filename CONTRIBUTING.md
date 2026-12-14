# Contributing to MachinaGuard

Conventions for the two-person team working on this repository.

## Branching

```
main       protected, always deployable, tagged releases
develop    protected, integration branch, CI must be green
feature/*  new functionality
fix/*      bug fixes
chore/*    tooling, config, dependencies
docs/*     documentation only
test/*     test-only changes
refactor/* behaviour-preserving changes
```

Branch naming: `<type>/mg-<issue-number>-<kebab-case-summary>`

```
feature/mg-12-machine-crud
fix/mg-31-chart-timezone-offset
```

**Never commit directly to `main` or `develop`.** Rebase your branch on `develop` before opening a pull request. Never rebase a branch someone else has already pulled.

## Commit messages

[Conventional Commits](https://www.conventionalcommits.org/). The scope is the backend module or frontend feature.

```
feat(asset): add machine CRUD endpoints
fix(telemetry): correct UTC offset in trend query
test(iam): cover refresh token rotation
docs(arch): add ADR for sensor storage format
chore(infra): add Docker configuration
```

Types: `feat`, `fix`, `docs`, `test`, `refactor`, `chore`, `perf`.

Write the subject in the imperative mood, under 72 characters, with no trailing period. Explain *why* in the body when the reason isn't obvious from the diff.

## Pull requests

- Every PR is reviewed by the other team member, including small ones. Both of us need to understand the whole system — review is how that happens.
- Keep PRs under roughly 400 lines where possible. Large PRs get rubber-stamped, which defeats the purpose.
- Squash-merge into `develop`. Merge-commit `develop` into `main` at release.
- Link the issue the PR closes.

## Definition of Done

An issue is done when all of the following are true:

- [ ] Code is merged into `develop`
- [ ] Tests are written and passing
- [ ] CI is green
- [ ] New endpoints appear in the OpenAPI spec
- [ ] Reviewed by the other team member
- [ ] Demoable end to end
- [ ] No `TODO` without a linked issue number

## Secrets

No credentials, API keys, tokens or passwords in the repository — ever. Configuration comes from environment variables; `.env.example` documents every variable with placeholder values.

If a secret is ever committed, treat it as compromised and rotate it immediately. Removing it in a later commit does not remove it from history.

## Working rhythm

| When | What | Duration |
|---|---|---|
| Monday | Plan the week, pull issues into In Progress | 30 min |
| Wednesday | Blockers only | 15 min |
| Sunday | Demo the week's work running, then write the retro | 45 min |

Nobody holds more than two In Progress issues at a time. Retro notes go in `docs/weekly-log.md`.
