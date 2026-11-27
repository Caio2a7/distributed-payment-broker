"""Le os .jtl dos degraus de scripts/knee.sh e calcula Knee e Usable Capacity.

Knee: degrau de potencia (vazao/latencia media) maxima entre os degraus sem erro (< 1%); depois dele a
vazao para de crescer e a latencia sobe. Usable Capacity: maior vazao com < 0,1% de erros e p95 <= 1 s.
"""
import csv, re, statistics, sys

rows = []
for f in sorted(sys.argv[1:], key=lambda f: int(re.findall(r'(\d+)\.jtl', f)[0])):
    n = int(re.findall(r'(\d+)\.jtl', f)[0])
    r = list(csv.DictReader(open(f)))
    t0 = min(int(x['timeStamp']) for x in r)
    r = [x for x in r if int(x['timeStamp']) >= t0 + 10000]  # descarta 10 s de aquecimento
    dur = (max(int(x['timeStamp']) + int(x['elapsed']) for x in r) - t0 - 10000) / 1000
    lat = sorted(int(x['elapsed']) for x in r)
    err = 100 * sum(x['success'] != 'true' for x in r) / len(r)
    x_, r_ = len(r) / dur, statistics.mean(lat)
    rows.append((n, x_, r_, lat[int(.95 * len(lat)) - 1], err, 1000 * x_ / r_))

print('usuarios  vazao(req/s)  media(ms)  p95(ms)  erros%  potencia')
for n, x_, r_, p95, e, p in rows:
    print(f'{n:8d}  {x_:12.1f}  {r_:9.0f}  {p95:7d}  {e:6.2f}  {p:8.1f}')
ok = [r for r in rows if r[4] < 1]
assert ok, 'nenhum degrau sem erro'
k = max(ok, key=lambda r: r[5])
print(f'Knee: {k[0]} usuarios, {k[1]:.1f} req/s')
u = [r for r in rows if r[4] < 0.1 and r[3] <= 1000]
if u:
    u = max(u, key=lambda r: r[1])
    print(f'Usable Capacity: {u[1]:.1f} req/s ({u[0]} usuarios)')
