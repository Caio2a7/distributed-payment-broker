# roda na EC2 apps: espera os circuit breakers dos dois orchestrators chegarem ao estado pedido
# uso: python3 - ESTADO cb... < espera-cbs.py
import json, sys, time, urllib.request

alvo, cbs = sys.argv[1], sys.argv[2:]
fim = time.time() + 180
while True:
    try:
        est = {p: json.load(urllib.request.urlopen(f"http://localhost:{p}/actuator/circuitbreakers", timeout=5))["circuitBreakers"]
               for p in (8100, 8101)}
        if all(est[p][c]["state"] == alvo for p in est for c in cbs):
            break
    except OSError:
        pass
    if time.time() > fim:
        sys.exit(f"circuit breakers nao chegaram a {alvo}")
    time.sleep(0.5)
for p in est:
    print(f"{p}: " + " ".join(f"{c}={est[p][c]['state']}" for c in sorted(est[p])))
