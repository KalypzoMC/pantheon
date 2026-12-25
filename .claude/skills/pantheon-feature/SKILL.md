---
name: pantheon-feature
description: Take a new or changed part of Pantheon's public API from the idea to a pull request - decide whether it belongs in Pantheon, draft it, have it reviewed independently by a plugin developer and by a Pantheon maintainer, get the user's decision, then implement it. Use whenever someone wants to add, change or remove something plugins can see (module api, public events, PlayerService, PanPlayer, stores, language, audit), or asks "does this belong in Pantheon?", "should Pantheon offer X?" or "design an API for X", even without the word API. Not for bug fixes, internal refactorings, docs or builds that leave the public API unchanged.
---

# Pantheon feature

Developer experience comes first in Pantheon, and a published API is hard to take back. So the shape is
settled by people who did not design it, before any code is written.

Keep the user informed in their language. Code, Javadoc and commits are English, `docs/*.md` is German.

## 1. Does it belong in Pantheon?

Read the code first, then answer:

- Who needs it? Name real callers and search for them. One caller is a warning sign, not a veto.
- What can a plugin do today, and what exactly is bad about it?
- Which part is a network-wide fact or mechanism (Pantheon), and which is the rule of one feature (plugin)?

"No" and "not yet" are good results. Then stop, say why, and name what would change the answer.

## 2. Draft

Write a short draft to the scratchpad:

- the signatures with the core of their Javadoc
- one real use case as plugin code
- at least one serious alternative, written out just as fairly
- the contract: thread, order, delivery, what happens on an Agora outage, on reconnect, at plugin start and disable,
  and what happens because every server runs the code
- what changes in `api`, `core`, `paper`, `velocity`, Agora and the protocol, and whether it is compatible
- what is left out on purpose

Prove statements about existing behaviour with `file:line`. Mark the rest as assumptions.

## 3. Two independent reviews, in parallel

Start two fresh agents, never forks: they must not know the conversation or which option you prefer. Tell both that
"reject" is a welcome answer, that they only read, and that they report problems by severity with `file:line` and
separate what they checked from what they assume.

**Plugin developer** - knows the Paper API, is new to Pantheon.
1. Gets only the need and the bare signatures, reads `api`, the README and the user docs, and writes down a first
   verdict: Where would I look for this? Would I find it under this name? What would I get wrong without Javadoc?
2. Writes the plugin code for three realistic tasks, with the draft and with alternatives of their own. One task must
   be something that may happen only once in the network.
3. Only then reads the draft and its reasoning, checks it against the code, and says whether the verdict changed.

**Pantheon maintainer** - has to live with it for years.
1. Is the feature worth its permanent cost, or does it belong in a plugin?
2. Does it fit the existing concepts, threads and shutdown order? Can it grow without breaking callers?
3. Which states does the draft miss: races, reconnect, relogin, switch of the proxy, local memory mode?
4. Is there a smaller version that solves the same need?

Check findings that change the design yourself before you accept them. If a review overturns the shape of the API,
change the draft and let the same reviewer look at the new shape once.

## 4. The user decides

Present the revised draft, the objections that remain, your recommendation and the open questions. Say openly where a
review changed your mind. Do not implement before the user agrees. If they already asked for the finished feature,
that is the agreement: go on, and only stop if a review rejects the feature or an open question changes what is built.

## 5. Implement

- Own branch from `origin/main`, in a worktree. Tests first for every row of the behaviour table.
- Javadoc states the traps a review found, above all "runs on every server" and "not repeated after an outage".
- Update the matching file in `docs/`, and the README if a plugin developer should discover the feature there.
- Run the full build, then open a pull request against `main`. Never merge or release without being asked.
- Say what plugins must wait for: they can use the API only after a Pantheon release that is rolled out first.
