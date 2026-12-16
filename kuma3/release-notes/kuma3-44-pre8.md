**Cards no longer come back right after Good (RWKV-Instant)**
- With RWKV-Instant, a card you answered Good could come back 30 to 60 seconds later, although its new interval was weeks. It happened most with cards you had answered Again shortly before.
- While kuma3 rebuilt its RWKV state in the background, the answered card kept its score from before the answer. kuma3 now drops that old score until the new one is ready.
- Includes everything from v44-pre1 to pre7.
