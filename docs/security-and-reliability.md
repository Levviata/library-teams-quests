# Request limits, reward delivery and data safety

## Network limits (`config/reflib_net.properties`, written with defaults on first start)

Only what a client sends *to the server* is limited. Every value is range-checked; a bad value keeps its default.

| key | default | meaning |
|---|---|---|
| `frame_burst` / `frames_per_second` | 120 / 100 | frames per player (every fragment is a frame) |
| `byte_burst` / `bytes_per_second` | 1 MiB / 256 KiB | frame bytes per player, counted before anything is decoded |
| `ordinary_burst` / `ordinary_per_second` | 40 / 20 | whole messages of ordinary cost |
| `expensive_burst` / `expensive_per_second` | 6 / 1 | whole messages registered as expensive |
| `max_queued_per_player` / `max_queued_total` | 64 / 2048 | messages accepted but not yet run on the server thread; more are refused |
| `max_pending_transfers` | 256 | unfinished fragmented messages, all senders |
| `max_pending_bytes_per_sender_kib` / `..._total_kib` | 16384 / 65536 | memory unfinished fragments may hold |
| `disconnect_after_refused` / `violation_window_seconds` | 2000 / 10 | refused frames within the window after which a player is disconnected (0 = never) |
| `warn_interval_seconds` | 30 | at most one log line per kind per interval |

Unchanged: 4 pending transfers per sender, 30 s transfer timeout, 8 MiB per message, 28 000 bytes per fragment.

Order of checks for an incoming frame: frame/byte bucket → message-set signature → message id exists and is addressed to
this side → message bucket (once, on the message's first frame, so a fragmented message is judged before memory is kept for
it) → reassembly (per-type size cap, message type pinned across fragments) → work-count slot → scheduled on the server thread.

## Per-operation limits (`config/reflibquests/limits.properties`)

`net.<kind>.burst`, `net.<kind>.per_second`, `net.<kind>.max_bytes` for `claim_reward`, `check_task`, `submit_task`,
`toggle_pin`, `claim_emergency`, `edit`, `claim_all`, `language`, `advancements`, `save_screen_config`
(the last four and `claim_all` are charged to the *expensive* budget as well).
Other keys: `locale_cache_size` (16), `max_held_rewards_per_player` (4096), `max_deferred_requests` (256),
`max_deferred_requests_per_player` (32), `max_item_reward_count` (65536), `observation_refresh_ticks` (10),
`in_doubt_command_rewards` (`hold` | `redeliver`, default `hold`).

## Reward delivery

* A table reward is walked to its leaves; each leaf is given or reported. `GRANTED`, `PARTIAL` (the reward counts as
  claimed, the failed leaves are kept as frozen entries in the player's held queue) or `FAILED` (nothing given, still claimable).
* Cycles, nesting deeper than 8, and a choice inside a table are permanent failures: logged, the player is told, not retried.
  Missing tables, unsupported types and failed grants are kept and retried.
* Loot crates are consumed on use, so what they fail to give goes into the same held queue (`crate:<table>`).
* Held queue entries are journaled: written as `DELIVERING` before the grant, removed after. After a crash such an entry is
  queued again, except rewards with side effects (command, custom, or a table containing one): those become `IN_DOUBT` and are
  resolved with `/rquests held_rewards <list|give|discard> [player]` (or `in_doubt_command_rewards=redeliver`).
* This is at-least-once for items/XP and at-most-once-until-an-operator-decides for commands. Exactly-once is not possible:
  the inventory and the journal are different files.

## Repeatable quests

A repeat is per player. Task progress still belongs to the team, but each member has their own cooldown: it starts when that
member has claimed everything they are owed (a team reward claimed by anyone counts for everybody), and it runs on its own.
When one runs out the quest repeats. A teammate who has not claimed by then is not waited for and loses nothing: their
unclaimed rewards of the finished run are written to their held rewards first (on disk, delivered when they are online in
that team), and only then is the quest reset. A team reward nobody claimed is carried once, to the first member.

Two things make a repeat wait instead: a `choice` reward that its owner has not picked (it cannot wait in a queue), and a
held queue that is full (`max_held_per_player`). Nothing is lost either way, and what was carried before the wait is not
carried again. A member who leaves the team is no longer owed anything. A quest with no rewards repeats after its cooldown.
Cooldowns saved by earlier versions (one per quest) still work.

## Quest Book on death

With `drop_book_on_death` off, the book a dying player keeps is written to their player tag file at the moment they die, not
held in memory. It is given back on respawn, or on login if they left on the death screen, and removed from the file only
after it is in the inventory (a crash in between gives a second book, never none). If it cannot be written, it drops like any
item.

## Files

Unreadable progress files are moved to `*.broken` / `*.broken-N` (never over an earlier one) and the `.bak` is tried; progress
files with skipped entries are copied to `*.invalid` first. Writes are fsynced before the atomic rename.
