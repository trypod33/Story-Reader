import hashlib, struct, time, json, urllib.request, urllib.parse, uuid

TRUSTED = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
MASK = 0xFFFFFFFF
CS64_FACTOR = 0x82893933
CS64_ADJ0 = 0xF2F90B1A
CS64_ADJ1 = 0x0B1A0000
COEFFS = (
    (0xE82E91B1, 0xB32700D0),(0x44DE24C6, 0x88DFF51D),(0x3BEB65BC, 0x29514038),
    (0xC89C5933, 0xB328CBDF),(0x8D1EC211, 0xD405B4D5),(0x314EF5D5, 0x26E55F3C),
    (0xE92491B1, 0x607801C6),(0xF0A5B9D5, 0x82B2C1FB),(0x06064CF3, 0xFA51A3DA),
    (0xDA79FA60, 0x207CC464),(0xBED20560, 0x3C3C74F3),(0x89F9C9F8, 0xD2D14B61),
    (0x35FA38C6, 0x2EA76A36),(0xB0EC89A1, 0x22E4F3F0),(0xC72C19A5, 0x67B44180),
    (0x1BD2FB59, 0x4A4B2A34),
)

def rol16(v):
    v &= MASK
    return ((v << 16) | (v >> 16)) & MASK

def words_le4_even(data):
    padded = data + b"\x00" * ((-len(data)) % 4)
    if not padded: return []
    words = list(struct.unpack("<%dI" % (len(padded)//4), padded))
    if len(words) % 2: words.append(0)
    return words

def cs64_digest(data, digest):
    key_a, key_b = struct.unpack_from("<II", digest)
    key_a |= 1; key_b |= 1
    factors = ((key_a * CS64_FACTOR) & MASK, (key_b * CS64_FACTOR) & MASK)
    terms = [(c * factors[i % 2]) & MASK for i, (c, _) in enumerate(COEFFS)]
    offsets = [o for _, o in COEFFS]
    for i, w in enumerate(words_le4_even(b"\x00" + data)):
        term = w * (key_a if i % 2 == 0 else key_b)
        off = rol16(w) * (0xEF0569FB if i % 2 == 0 else 0xC31713DB)
        if i == 0:
            term += CS64_ADJ0 * factors[0]
            off += CS64_ADJ1
        terms.append(term & MASK)
        offsets.append(off & MASK)
    swap_acc = swap_last = state = acc = 0
    for i in range(0, len(terms), 2):
        x, y = terms[i], terms[i+1]
        t = rol16((offsets[i] + x) & MASK)
        q = (t * 0x76F50F34) & MASK
        swap_acc += (rol16(q) * 0xC3EFEA97 + q) & MASK
        t = rol16((offsets[i+1] + y) & MASK)
        q = (t * 0x1881CE3C) & MASK
        swap_last = (rol16(q) * 0x35BD1EC9 + q) & MASK
        swap_acc = (swap_acc + swap_last) & MASK
        state = (state * key_a + x) & MASK
        state = (rol16(state) * 0xCF98B111) & MASK
        state = (rol16(state) * 0x87085B9F) & MASK
        state = (rol16(state) * 0x12CEB96D) & MASK
        state = (rol16(state) * 0x257E1D83) & MASK
        acc = (acc + state) & MASK
        t = (state * key_b + y) & MASK
        t = (rol16(t) * 0xA27416F5) & MASK
        t = (rol16(t) * 0xD38396FF) & MASK
        state = (rol16((rol16(t) * 0x7C932B89) & MASK) * 0xBFA49F69) & MASK
        acc = (acc + state) & MASK
    return swap_last ^ state, swap_acc ^ acc

def token_v2(unix_ts=None):
    ticks = time.time() if unix_ts is None else unix_ts
    ticks += 11644473600
    ticks -= ticks % 300
    ticks *= 10_000_000
    data = ("%d%s" % (ticks, TRUSTED)).encode("ascii")
    digest = hashlib.sha256(data).digest()
    cs64 = struct.pack("<II", *cs64_digest(data, digest)).hex().upper()
    return f"{cs64}-{digest.hex().upper()}"

# verify against edge_tts's own generator
import sys; sys.path.insert(0, "/usr/local/lib/python3.11/site-packages")
try:
    import edge_tts.drm as d
    mine = token_v2(1730480400.0)
    theirs = d.generate_sec_ms_gec_v2(1730480400.0)
    print("match:", mine == theirs, mine[:40], theirs[:40])
except Exception as e:
    print("edge_tts verify skipped:", e)
