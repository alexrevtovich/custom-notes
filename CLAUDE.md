# Pocket Notes

Claude Code implements PLAN.md and tests. Codex reviews only.

## Keep it small

- One Android module. Use direct Kotlin functions and existing APIs. Add a dependency or abstraction only when it solves a current problem more simply. No speculative features, custom tooling or unrelated refactors.
- Read relevant code once. Use Context7 for coding, reuse answers for unchanged APIs and versions. Send only public API questions. Keep secrets and personal content out of Git and prompts.
- Batch fixes. Run targeted tests while editing. Before release run Gradle tests, lint, build and PLAN.md checks. Preserve data across every update. Never uninstall or reset personal data.

## Review

After local checks, send all first-party code for initial review, including tests, configuration and new files. For follow-ups send all changes since review, affected context and open findings. Use full review if coverage is uncertain. Use UTF-8 stdin from PowerShell.

```powershell
$reviewPrompt | codex exec --sandbox read-only --model gpt-6.1-sol -c 'model_reasoning_effort="high"' -
```

Include relevant requirements and this instruction in the prompt.

> Review supplied text only. No commands, edits or delegation. Return PASS, missing context, or one line per concrete defect with location and impact. Skip style.

Verify findings, fix confirmed bugs together, retest and resubmit until explicit PASS or five substantive rounds per task. Provide missing context when requested. Errors never count as approval. No release with unreviewed changes or failed required checks.

## Reports

No routine narration, report files or pasted logs. Default to one line with result and APK path if built. Mention failed or skipped checks and blockers briefly. Give details only on request.
