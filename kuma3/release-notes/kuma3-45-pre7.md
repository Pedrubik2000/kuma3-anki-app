**RWKV**
- RWKV state is now stored in low-rank form by default, as on the desktop fork. With the same reviews, predicted recall on the phone stays within about 0.01 of the desktop's.
- A saved int8 or int4 setting moves to low-rank once. The first start after the update rebuilds the RWKV state.
- 'int4 cards, int8 notes' is no longer offered, because it can overflow on cards with thousands of answers.
