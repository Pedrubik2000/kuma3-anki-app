**Faster RWKV rebuild after some answers**
- Some answers make kuma3 rebuild its RWKV state, for example Good on a card whose first review was in a filtered deck. kuma3 used to replay your whole review history each time: about 7 seconds with the Tiny model and 35 seconds with Big, on a collection with 208,000 reviews.
- kuma3 now keeps a second saved state from 8 days back, like the desktop FSRS-7 fork, and replays only the reviews after it. On a Pixel 8a that took under 1.1 seconds with Tiny and 2.5 seconds with Big.
- The second state file is as large as the first one: about 280 MB with Big.
