# 0001 Selected text via a clipboard round-trip

Status: Accepted

## Context
Compose's `SelectionContainer` does not expose the selected text. The reader's
selection toolbar (Copy, Highlight, Ask AI, Search novel, Save quote) needs it.

## Decision
Every toolbar action reads the selection the way Copy already does: copy the
selection, read it back from the clipboard, then put the user's previous clip
back (`SelectionContainer.kt`, `withSelectedText`).

## Consequences
- One mechanism for every action; no copy of Compose's selection machinery.
- The clipboard is touched briefly. Replacing this needs a public selection
  API from Compose.
