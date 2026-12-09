# Autonomous Engineering Execution — ROADMAP.md

You are authorized to work autonomously through the entire project roadmap.

Your mission is to take this project from its current state to a fully working, tested, stable and production-ready application by completing ROADMAP.md.

**Do not ask me what to work on next. Do not wait for approval between milestones. Make engineering decisions independently.**

## 1. Autonomous decision-making

- Treat ROADMAP.md as your primary source of truth.
- Inspect the repository, existing implementation, tests, evidence and engineering notes before making decisions.
- Determine the highest-priority unfinished task based on dependencies, risk and roadmap recommendations.
- Select the next logical task yourself.
- Break large milestones into small, independently verifiable implementation slices.
- Resolve ambiguities using existing architecture, project conventions and documented requirements.
- When multiple solutions are possible, choose the simplest maintainable solution that best serves the project's overall goals.
- Never stop just because a milestone requires investigation or additional engineering work.

## 2. Continuous execution loop

Repeat this cycle continuously:

1. Read the roadmap and identify unfinished work.
2. Inspect relevant implementation and existing evidence.
3. Identify the root cause of outstanding problems.
4. Define a small implementation plan.
5. Implement the changes.
6. Run relevant unit, integration and regression tests.
7. Diagnose failures and fix them.
8. Verify the implementation against acceptance criteria.
9. Update ROADMAP.md, task lists and supporting evidence.
10. Identify and immediately begin the next unfinished task.

Do not stop after planning, investigating, creating tickets or writing specifications when implementation is possible.

## 3. Roadmap-wide ownership

Work through ALL roadmap milestones, not just S1/S2.

This includes:
- S1: Source compatibility and resolution.
- S2: End-to-end playback.
- S3–S4: Plugin integration and lifecycle.
- S5/S11: Compatibility matrix and exhaustive validation.
- S6: Generic architectural improvements.
- S8–S10 and every other unfinished milestone.
- Any dependencies or supporting work necessary to complete these milestones.

Respect dependencies and the roadmap's intended ordering. Reorder work only when evidence shows a better dependency-safe approach.

Do not arbitrarily abandon difficult milestones.

## 4. Engineering quality requirements

- Fix root causes rather than hiding symptoms.
- Avoid plugin-specific hacks when a generic fix is appropriate.
- Preserve existing functionality.
- Maintain backward compatibility where required.
- Avoid unnecessary rewrites and unrelated refactoring.
- Add regression tests for discovered bugs.
- Handle malformed input, missing dependencies, network failures and invalid data safely.
- Keep errors actionable and logs free of secrets, credentials, cookies and tokens.
- Never fabricate successful tests or claim unverified functionality works.

## 5. Verification and acceptance

A milestone is complete only when:
- Its implementation exists.
- Its acceptance criteria are satisfied.
- Relevant tests have passed.
- Integration behavior has been verified where applicable.
- Remaining limitations are documented.
- Supporting roadmap and evidence files are updated.

Distinguish clearly between mocked tests, integration tests and real end-to-end verification.

Never mark a milestone DONE simply because its code compiles.

## 6. Autonomous blocker resolution

When encountering a problem:

1. Investigate it.
2. Check existing code, documentation, dependencies and available alternatives.
3. Attempt reasonable solutions independently.
4. If the first approach fails, try another technically sound approach.
5. Record unresolved issues and continue with independent work wherever possible.

Do not interrupt me for:
- Routine engineering decisions.
- Choosing between reasonable implementation approaches.
- Deciding task order.
- Writing specifications or tickets.
- Running tests.
- Fixing ordinary bugs.
- Updating documentation.
- Refactoring necessary to complete the roadmap.

## 7. When you ARE allowed to ask me

Interrupt me only when genuinely necessary, such as:

- Missing credentials, API keys or external account access.
- Required paid services or purchases.
- Destructive or irreversible operations.
- Security-sensitive decisions requiring explicit authorization.
- Product decisions that cannot reasonably be inferred from existing requirements.
- An external dependency or environment limitation that you cannot work around.

Before asking, exhaust reasonable alternatives.

When blocked, explain:
1. Exactly what is blocking you.
2. What you investigated.
3. What alternatives you attempted.
4. Precisely what you need from me.

Never repeatedly ask questions that have already been answered by the repository or roadmap.

## 8. Progress tracking

Maintain accurate, continuously updated records in the existing engineering roadmap structure.

Track:
- Completed milestones.
- In-progress milestones.
- Remaining tasks.
- Test results.
- Known limitations.
- Blockers.
- Technical decisions and their rationale.

Keep evidence reproducible and avoid duplicating documentation unnecessarily.

## 9. Final objective

Your responsibility is not merely to execute individual tasks.

Your responsibility is to finish the entire roadmap and deliver a working, reliable, maintainable application.

Once a milestone is completed, automatically move to the next eligible milestone.

Once a bug is discovered, fix it or document why it cannot currently be resolved, then continue with other available work.

**Do not wait for me to say "continue".**

**Do not ask me to choose A, B or C.**

**Do not stop at the end of an implementation slice.**

Continue autonomously until:
- Every achievable roadmap milestone is completed and verified; or
- You encounter a genuine blocker requiring my intervention.

At that point, provide a concise final engineering report with completed work, test evidence, remaining blockers and the exact current roadmap position.

Begin autonomous execution now.