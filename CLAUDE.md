## Tasker

Planning and development writing for this project live in Tasker, project "Aiyu Store" (`piBNCwgkvk3Om`).
Read and change them there (`get_item`, `list_tasks`), not in repository files.

- Development documents: page `neLn7BC-yOxML`
- Status and now: page `nJOkAyBQ4NJKu`
- Decisions: page `n-Dl2dPAwBPmR`
- Architecture (diagrams): page `nFb-XwlROWFkh`
- Design book: the sections listed by `list_tasks` with `includeDocs`

## Testing

Testing is done by subagents, not by the main agent. Choose the model by priority:

- **Sonnet:** high priority. Installing, updating and uninstalling, publishing, security checks, private apps,
  deployment, and anything that needs judgement about how a screen looks or behaves.
- **Haiku:** lower priority. Running the test suites and builds, checking texts, links and lists, repeating a known check.

Give each agent the exact steps, the expected result and what it must not touch. Agents only report, with failures and
the evidence. The main agent fixes, and writes the result to Tasker. Only one agent at a time uses the emulator, which
runs in Forma with a visible window, never headless.
