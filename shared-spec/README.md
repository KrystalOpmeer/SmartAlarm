# shared-spec

Platform-neutral golden cases. Android and iOS must both pass every file here; a semantic change starts here.

| File | Producer | Consumers |
|---|---|---|
| `recurrence-cases.json` | `tools/recurrence_reference.py` (Python stdlib `zoneinfo`) | Android `core/domain` `RecurrenceGoldenTest`; iOS `Domain` (not started) |
| `decision-cases.json` | not yet (task 2.x, rule 5) | — |

## Recurrence semantics (version 1)

- The next occurrence is strictly after `now`.
- A wall time inside a DST gap rings at the instant the gap ends (for example 02:30 on a spring-forward night rings at 03:00).
- A wall time inside a DST overlap rings once, at the earlier instant.
- Each local date yields at most one instant. `repeatDays` empty means a one-off at the next matching time.

## Changing the cases

```
python shared-spec/tools/recurrence_reference.py --write   # regenerate after editing CASES
python shared-spec/tools/recurrence_reference.py --check   # CI: file matches the reference
```

Never hand-edit the JSON. Add a case to `CASES` with a description of why it exists, regenerate, and hand-check `expectedLocal`.
