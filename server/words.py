"""Turn Qwen4's tiktoken.model into a file that the app can map into memory: words.py tiktoken.model words.bin

Header of four numbers (words, slots, bytes, 0), where each word starts, the hash table, then the words. Little-endian."""
import base64, struct, sys
import array

words = {}
for line in open(sys.argv[1], "rb"):
    word, rank = line.split()
    words[int(rank)] = base64.b64decode(word)
assert sorted(words) == list(range(len(words)))
slots, table = 1 << 20, array.array("i", [-1]) * (1 << 20)
for rank, word in sorted(words.items()):
    h = 2166136261
    for b in word:
        h = (h ^ b) * 16777619 & 0xFFFFFFFF
    at = (h ^ h >> 15) & (slots - 1)
    while table[at] >= 0:
        at = at + 1 & (slots - 1)
    table[at] = rank
starts, all_words = array.array("i", [0]), bytearray()
for rank in range(len(words)):
    all_words += words[rank]
    starts.append(len(all_words))
with open(sys.argv[2], "wb") as f:
    f.write(struct.pack("<4i", len(words), slots, len(all_words), 0) + starts.tobytes() + table.tobytes() + all_words)
print(len(words), "words")
