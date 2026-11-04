"""Standalone port of edge-tts 7.3.1 DRM token (Sec-MS-GEC v2). Verified against edge_tts."""
import struct, time

TRUSTED = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
WIN_EPOCH = 11644473600
M = 0xFFFFFFFF

SHA256_SCHEDULE = (3945054110, 358115615, 2696978146, 217723578, 2787307148, 3520959633, 3235718560, 4192668342, 4039316851, 1884868174, 1904797190, 15051571, 3529027680, 1920361828)
ROUND_CONSTANTS = (1116352408, 1899447441, 3049323471, 3921009573, 961987163, 1508970993, 2453635748, 2870763221, 3624381080, 310598401, 607225278, 1426881987, 1925078388, 2162078206, 2614888103, 3248222580, 3835390401, 4022224774, 264347078, 604807628, 770255983, 1249150122, 1555081692, 1996064986, 2554220882, 2821834349, 2952996808, 3210313671, 3336571891, 3584528711, 113926993, 338241895, 666307205, 773529912, 1294757372, 1396182291, 1695183700, 1986661051, 2177026350, 2456956037, 2730485921, 2820302411, 3259730800, 3345764771, 3516065817, 3600352804, 4094571909, 275423344, 430227734, 506948616, 659060556, 883997877, 958139571, 1322822218, 1537002063, 1747873779, 1955562222, 2024104815, 2227730452, 2361852424, 2428436474, 2756734187, 3204031479, 3329325298)
SHA256_ADJUSTMENT = 0xC9DC06A7
BLOCK_CONSTANTS = ROUND_CONSTANTS[:14] + (SHA256_ADJUSTMENT,) + ROUND_CONSTANTS[15:]
SIGMA0_ADJ = 0x059C0B80
SIGMA1_ADJ = 0x000B92C0
SHA256_INITIAL = (1779033703, 3144134277, 1013904242, 2773480762, 1359893119, 2600822924, 528734635, 1541459225)
SHA256_STATE = (4255104674, 2435071207, 3192492180, 3442351626, 1811967817, 79508907, 4272990180, 66059218)
COEFFS = ((0xE82E91B1, 0xB32700D0),(0x44DE24C6, 0x88DFF51D),(0x3BEB65BC, 0x29514038),(0xC89C5933, 0xB328CBDF),(0x8D1EC211, 0xD405B4D5),(0x314EF5D5, 0x26E55F3C),(0xE92491B1, 0x607801C6),(0xF0A5B9D5, 0x82B2C1FB),(0x06064CF3, 0xFA51A3DA),(0xDA79FA60, 0x207CC464),(0xBED20560, 0x3C3C74F3),(0x89F9C9F8, 0xD2D14B61),(0x35FA38C6, 0xBB04A2C1),(0xCB49E3C6, 0xC5626167))
CS64_FACTOR = 0x82893933
CS64_ADJ0 = 0xF2F90B1A
CS64_ADJ1 = 0x0B1A0000

def rol16(v): v &= M; return ((v << 16) | (v >> 16)) & M

def words_le4_even(data):
    padded = data + b"\x00" * ((-len(data)) % 4)
    if not padded: return []
    w = list(struct.unpack("<%dI" % (len(padded)//4), padded))
    if len(w) % 2: w.append(0)
    return w

def sigma0(v): v &= M; return ((v >> 7) ^ (v << 25) ^ (v >> 18) ^ (v << 14) ^ (v >> 3)) & M
def sigma1(v): v &= M; return ((v >> 17) ^ (v << 15) ^ (v >> 19) ^ (v << 13) ^ (v >> 10)) & M

def expand(words, first=16):
    for i in range(first, 64):
        x, y = words[i-2], words[i-15]
        s1 = ((x >> 17) ^ (x << 15) ^ (x >> 19) ^ (x << 13) ^ (x >> 10)) & M
        s0 = ((y >> 7) ^ (y << 25) ^ (y >> 18) ^ (y << 14) ^ (y >> 3)) & M
        words.append((s1 + words[i-7] + s0 + words[i-16]) & M)

def rounds(state, words, first_round=0, block_constants=ROUND_CONSTANTS):
    a, b, c, d, e, f, g, h = state
    for i in range(first_round, 64):
        s1 = (((e >> 6) | (e << 26)) ^ ((e >> 11) | (e << 21)) ^ ((e >> 25) | (e << 7))) & M
        t1 = (h + s1 + (g ^ (e & (f ^ g))) + block_constants[i] + words[i]) & M
        s0 = (((a >> 2) | (a << 30)) ^ ((a >> 13) | (a << 19)) ^ ((a >> 22) | (a << 10))) & M
        t2 = (s0 + ((a & b) | (c & (a | b)))) & M
        a, b, c, d, e, f, g, h = (t1 + t2) & M, a, b, c, (d + t1) & M, e, f, g
    return (a, b, c, d, e, f, g, h)

def sha256_init(data7):
    words = [0]*14 + [int.from_bytes(data7[:3], "big")]
    words.append(int.from_bytes(data7[3:7], "big"))
    for index in range(16, 30):
        value = SHA256_SCHEDULE[index - 16]
        if index - 2 >= 14:
            value += (sigma1(words[index-2]) ^ SIGMA1_ADJ) if index == 16 else sigma1(words[index-2])
        if index - 7 >= 14:
            value += words[index-7]
        if index - 15 >= 14:
            value += (sigma0(words[index-15]) ^ SIGMA0_ADJ) if index == 29 else sigma0(words[index-15])
        words.append(value & M)
    words.append((sigma1(words[28]) + words[23] + sigma0(words[15]) + words[14] + SHA256_ADJUSTMENT - ROUND_CONSTANTS[14]) & M)
    expand(words, 31)
    working = rounds(SHA256_STATE, words, 14, BLOCK_CONSTANTS)
    return tuple((x + y) & M for x, y in zip(SHA256_INITIAL, working))

def sha256_digest(data):
    assert len(data) >= 7
    length = 57 + len(data)
    padded = data[7:] + b"\x80" + b"\x00" * ((55 - length) % 64)
    padded += struct.pack(">Q", length * 8)
    state = sha256_init(data[:7])
    for off in range(0, len(padded), 64):
        words = list(struct.unpack(">16I", padded[off:off+64]))
        expand(words, 16)
        working = rounds(state, words, 0)
        state = tuple((x + y) & M for x, y in zip(state, working))
    return struct.pack(">8I", *state)

def cs64_digest(data, digest):
    key_a, key_b = struct.unpack_from("<II", digest)
    key_a |= 1; key_b |= 1
    factors = ((key_a * CS64_FACTOR) & M, (key_b * CS64_FACTOR) & M)
    terms = [(c * factors[i % 2]) & M for i, (c, _) in enumerate(COEFFS)]
    offsets = [o for _, o in COEFFS]
    for i, w in enumerate(words_le4_even(b"\x00" + data)):
        term = w * (key_a if i % 2 == 0 else key_b)
        off = rol16(w) * (0xEF0569FB if i % 2 == 0 else 0xC31713DB)
        if i == 0:
            term += CS64_ADJ0 * factors[0]
            off += CS64_ADJ1
        terms.append(term & M)
        offsets.append(off & M)
    swap_acc = swap_last = state = acc = 0
    for i in range(0, len(terms), 2):
        x, y = terms[i], terms[i+1]
        t = rol16((offsets[i] + x) & M)
        q = (t * 0x76F50F34) & M
        swap_acc += (rol16(q) * 0xC3EFEA97 + q) & M
        t = rol16((offsets[i+1] + y) & M)
        q = (t * 0x1881CE3C) & M
        swap_last = (rol16(q) * 0x35BD1EC9 + q) & M
        swap_acc = (swap_acc + swap_last) & M
        state = (state * key_a + x) & M
        state = (rol16(state) * 0xCF98B111) & M
        state = (rol16(state) * 0x87085B9F) & M
        state = (rol16(state) * 0x12CEB96D) & M
        state = (rol16(state) * 0x257E1D83) & M
        acc += state
        t = (state * key_b + y) & M
        t = (rol16(t) * 0xA27416F5) & M
        t = (rol16(t) * 0xD38396FF) & M
        state = (rol16((rol16(t) * 0x7C932B89) & M) * 0xBFA49F69) & M
        acc = (acc + state) & M
    return swap_last ^ state, swap_acc ^ acc

def token_v2(unix_ts=None):
    ticks = time.time() if unix_ts is None else float(unix_ts)
    ticks += WIN_EPOCH
    ticks -= ticks % 300
    ticks *= 10_000_000
    data = ("%d%s" % (ticks, TRUSTED)).encode("ascii")
    digest = sha256_digest(data)
    cs64 = struct.pack("<II", *cs64_digest(data, digest)).hex().upper()
    return f"{cs64}-{digest.hex().upper()}"

if __name__ == "__main__":
    import sys
    sys.path.insert(0, "/usr/local/lib/python3.11/site-packages")
    import edge_tts.drm as d
    for ts in (1730480400.0, 1799000000.7, 1234567890.0):
        mine, theirs = token_v2(ts), d.generate_sec_ms_gec_v2(ts)
        print(ts, "MATCH" if mine == theirs else f"MISMATCH\n  mine   {mine}\n  theirs {theirs}")
