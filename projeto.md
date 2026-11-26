> Documento do trabalho 1 (arquitetura anterior ao middleware). Gateway, protocolo e comunicação entre nós mudaram: ver `docs/middleware.md`. As regras de negócio (seção 2) continuam válidas, exceto o status, que agora trafega como ordinal (`PENDING`=0 ... `FAILED`=4).

Plataforma acadêmica de adquirência de cartão em Java 21: valida o cartão, calcula o MDR, registra a transação e credita o líquido ao lojista. Três processos independentes falam um protocolo binário próprio sobre TCP; o cliente entra por UDP, TCP, HTTP ou gRPC. Todo estado é em memória (`TransactionRepository` e `MerchantRepository` isolam essa escolha). Referências no formato `Arquivo.java:linha` apontam para `dpb-*/src/main/java/br/ufrn/dpb/...`.

## 1. Visão geral

| Componente | Estado | Papel |
|---|---|---|
| Gateway (`dpb-gateway`) | Quase stateless: só `ServiceRegistry` e contador do balanceador (volátil; os nós se re-registram) | Único que escuta (9090 UDP+TCP, 8080 HTTP, 50051 gRPC); roteia, balanceia, traduz protocolos |
| Authorizer (`dpb-authorizer`) | Mapa local de transações por fingerprint | Valida cartão, MDR, idempotência; N instâncias |
| Ledger (`dpb-ledger`) | **Stateful e único**: saldos dos lojistas | Fonte da verdade financeira; escritas serializadas por 1 thread |

- Topologia em estrela: Authorizer e Ledger **só abrem conexões de saída** para a 9090 e as mantêm; auto-registram-se com `REGISTER`.
- Authorizer **não** fala direto com o Ledger: abre uma 2ª conexão ao gateway e envia `LEDGER_REQUEST`; o gateway converte em `REQUEST` ao ledger. Motivos: ledger não escuta porta alguma, acoplamento mínimo (só `GATEWAY_HOST:PORT`), descoberta/falha/timeout num ponto só. Custo: 1 hop extra e gateway como SPOF.
- `Message`, `Marshaller`, `SingleSocketChannel` e `LedgerOperationDTO` ficam no módulo comum `dpb-middleware` (`br.ufrn.dpb.middleware.*`), de que os 3 serviços dependem; o `maven-shade-plugin` o embute em cada JAR, que continua autocontido. O middleware traz também os Remoting Patterns: `@OnMessage` marca o handler no controller e o `Invoker` despacha por reflexão (`REQUEST` → método anotado → `RESPONSE`; exceção → `ERROR` com a mensagem da causa). `Broker`/`UDPServer` vêm da versão antiga e não são usados pelos serviços.
- Dependências externas: só o gateway (`grpc-netty-shaded`, `grpc-stub` 1.58.0). Middleware, Authorizer e Ledger usam só a stdlib.
- Camadas em Authorizer/Ledger: `Main` (composition root manual + laço de leitura) → `controller` (`byte[]` ↔ DTO) → `service` → `repository` (interface + in-memory); `model` valida invariantes no construtor; `dto` são `record`s com `toBytes`/`fromBytes`.

## 2. Regras de negócio

### 2.1 Cartão (`CreditCard.java:12-27`)
Validações em ordem; qualquer falha lança `IllegalArgumentException` **antes** de existir transação (objeto sempre válido):
mês 1-12 → validade (`YearMonth` não anterior a agora; vale até o fim do mês) → `\d{13,19}` + Luhn → bandeira por regex.

Luhn só filtra erro de digitação, não é segurança. Soma da direita p/ esquerda, dobrando 1 em 2 a partir do 2º dígito; dobro > 9 perde 9; válido se soma % 10 == 0. `4111111111111111` soma 30 → válido.

`dpb-authorizer/.../model/CreditCard.java:59-73`
```java
for (int i = number.length() - 1; i >= 0; i--) {
    if (shouldDouble) {
        int luhnDouble = 2 * Character.getNumericValue(number.charAt(i));
        if (luhnDouble > 9) { luhnSum = luhnSum + (luhnDouble - 9); }
        else { luhnSum = luhnSum + luhnDouble; }
        shouldDouble = false;
    } else {
        luhnSum = luhnSum + Character.getNumericValue(number.charAt(i));
        shouldDouble = true;
    }
}
return luhnSum % 10 == 0;
```
*(trecho com chaves condensadas; original em 4 linhas por `if/else`.)*

**Bandeiras** (`CreditCard.java:30-34`): enum de regex avaliado na **ordem de declaração**, primeira que casa vence (`brandFromCardNumber`, `:42-49`). `ELO` vem antes de `VISA` porque prefixos Elo (4011, 438935, 4576) também começam com 4: com Visa primeiro, todo Elo pagaria 2% em vez de 3%. A ordem do enum é comportamento.

### 2.2 MDR e cálculo em centavos
Percentual = base da bandeira (Visa/Mastercard 2, Elo/Hipercard 3, Amex 4) + 1 ponto por parcela além da 1ª. Sem teto: parcelas demais tornam o líquido negativo e `Transaction` rejeita (`Invalid liquid amount`).

`dpb-authorizer/.../service/PaymentService.java:55-61`
```java
long basePercentage = switch (brand) {
    case VISA, MASTERCARD -> 2;
    case ELO, HIPERCARD -> 3;
    case AMEX -> 4;
};
long totalPercentage = basePercentage + (installments > 1 ? (installments - 1) : 0);
return grossAmount * totalPercentage / 100;
```
- Multiplica **antes** de dividir (`1999 * 2 / 100 = 39`; ao contrário seria 38); truncamento da fração de centavo favorece o lojista.
- `switch` exaustivo: bandeira nova sem taxa não compila.
- Dinheiro é `long` em centavos: `double` acumula erro IEEE 754; `BigDecimal` aloca e impede CAS num campo. `long` permite `putLong` direto e `AtomicLong`.
- Ex.: Visa 1x 10000 → taxa 200, líquido 9800. Amex 3x 10000 → 6% → 600 / 9400.

### 2.3 Idempotência (HMAC-SHA256)
Fingerprint = `HMAC-SHA256(mid:cardNumber:grossAmount:installments)` em hex (64 chars) — `PaymentService.java:43-52`. Antes de processar, `findByFingerprint` (`:68`); duplicata é rejeitada com erro.

- HMAC (e não SHA puro): espaço de cartões é pequeno; sem o segredo ninguém pré-computa fingerprints, e o PAN não aparece em claro. Segredo é literal em `Main.java:21` do authorizer.
- Separador `:` evita ambiguidade entre campos.
- `Mac.getInstance` a cada chamada: `Mac` não é thread-safe; só o `SecretKeySpec` é compartilhado.
- **A operação NÃO entra no fingerprint:** estorno com os mesmos dados de um pagamento é visto como duplicata. Qualquer transação salva (inclusive `REJECTED`/`FAILED`) bloqueia nova tentativa idêntica.

### 2.4 Transação e operações
- `Transaction.java:53-85`: construtor valida MID de 15 dígitos, bruto > 0, taxa ≥ 0, parcelas > 0, `liquid == gross - fee` (redundante de propósito). Nasce `PENDING`.
- Status (código de 1 byte): `PENDING`=1, `REJECTED`=2, `ACCEPTED`=3 (nunca usado), `COMPLETED`=4, `FAILED`=5. Única regra: estados terminais são irreversíveis (`:87-92`); `status` é `volatile`.
- `processPayment` (`PaymentService.java:64-113`) salva `PENDING` **antes** de chamar o ledger (write-ahead da intenção). Desfecho: resposta ledger ≠ `ERROR` → `COMPLETED`; `ERROR` → `REJECTED`; exceção de I/O → `FAILED`. Erros de validação/duplicata lançam **sem** salvar nada.

| Operação | Cliente (ordinal do enum) | Ledger (`operationCode`) | Efeito |
|---|---|---|---|
| `PAYMENT` | 0 | 1 | `credit(líquido)` |
| `REFUND` | 1 | 2 | `refund(líquido)`, nunca abaixo de zero |

Contratos numéricos distintos por fronteira; ledger rejeita 0 e códigos desconhecidos (`LedgerController.java:17-31`). O valor ao ledger é sempre o **líquido**.

### 2.5 Saldos no ledger
`Merchant.balance` é `AtomicLong` em centavos (`Merchant.java:34-51`). `refund` usa `updateAndGet` com exceção se `amount > current`: saldo nunca negativo. Com 1 só thread escrevendo, o `AtomicLong` é defesa em profundidade e garante visibilidade de leitura. Cinco lojistas fixos carregados em `ledger/Main.java:31-35`.

## 3. Protocolo binário

Envelope único entre cliente↔gateway (UDP/TCP/gRPC), gateway↔authorizer e gateway↔ledger. Big-endian (default do `ByteBuffer`, = network byte order; Python usa `>` no `struct`).

| Offset | Bytes | Campo | Notas |
|---|---|---|---|
| 0 | 1 | `type` | código do tipo |
| 1 | 4 | `requestId` | `int`; correlação (essencial em UDP) |
| 5 | 4 | `payloadLength` | `int` |
| 9 | N | `payload` | formato depende do tipo |

Tipos (`Message.java:5-49`): `REQUEST`=1, `RESPONSE`=2, `HEARTBEAT`=3, `HEARTBEAT_ACK`=4 (reservado), `REGISTER`=5, `REGISTER_ACK`=6, `LEDGER_REQUEST`=7, `LEDGER_RESPONSE`=8, `ERROR`=99 (texto UTF-8).

- `Message` é imutável; `null` vira `byte[0]` e `payloadLength` é **derivado** do array (impossível declarar tamanho inconsistente).
- `LEDGER_REQUEST` existe para o gateway distinguir, na 9090, tráfego interno do authorizer do tráfego de cliente; ao falar com o ledger vira `REQUEST`.

**Marshaller** (`Marshaller.java:9-36`): `marshall` aloca um `ByteBuffer` do tamanho exato (9 + payload) e dá `put*` em sequência; `array()` serve direto, sem `flip`. `unmarshall(data, length)` usa `wrap(data, 0, length)` (o `limit` evita ler lixo do buffer UDP de 1024 B) e rejeita: tamanho < 9, `payloadLength < 0` ou maior que o restante, tipo desconhecido.

**Payloads** (strings = `[len 1 byte][UTF-8]`; inteiros BE):

- `PaymentRequestDTO` (58 B no exemplo): `midLen, mid(15), operation(1), cardLen, card, expMonth(4), expYear(4), grossAmount(8), installments(8)`.
- `PaymentResponseDTO` (74 B): `fpLen, fingerprint(64), status(1), liquidAmount(8)`.
- `LedgerOperationDTO` (25 B): `midLen, mid(15), operationCode(1), amount(8, líquido)`. Resposta do ledger: 8 B com o novo saldo.
- `REGISTER` leva `AUTHORIZER`/`LEDGER`; `HEARTBEAT`/`REGISTER_ACK` têm payload vazio.
- Layouts em `dto/*DTO.java` (`toBytes`/`fromBytes`); `scripts/unidade2/pay.py` monta o mesmo layout com `struct.pack`.

**Enquadramento no TCP: length-prefix de 4 bytes.** TCP é fluxo sem fronteiras (coalescência/fragmentação): cada `Message` vai precedida de um `int` com seu tamanho.

`dpb-middleware/.../channel/SingleSocketChannel.java:58-64`
```java
int length = inputStream.readInt();
if (length <= 0 || length > 65536) {
    throw new IOException("Invalid frame length: " + length);
}
byte[] data = new byte[length];
inputStream.readFully(data);
return marshaller.unmarshall(data, length);
```
`readFully` repete `read` até completar (resposta à fragmentação). O teto de 65536 evita `OutOfMemoryError` com frame corrompido; frame inválido gera `IOException` (fluxo perdeu a sincronia). UDP não usa prefixo (o datagrama é a unidade); gRPC é enquadrado pelo próprio protocolo.

## 4. Protocolos de entrada (gateway)

Todos terminam no mesmo bloco: `registry.getChannels(AUTHORIZER)` → `loadBalancer.choose` → `channelLock` → `writeMessage` + `readMessage` → devolve ao cliente no formato de origem.

| Protocolo | Porta / classe | Como encapsula a `Message` | Threads | `requestId` |
|---|---|---|---|---|
| UDP | 9090 / `GatewayUdpServer` | 1 `Message` por datagrama, sem prefixo; sem garantia de entrega | 1 de plataforma (`receive`); 1 virtual por datagrama | do cliente |
| TCP | 9090 / `GatewayTcpServer` | length-prefix de 4 B + `Message`; várias requisições por conexão | 1 de plataforma (`accept`); 1 virtual por conexão | do cliente |
| HTTP | 8080 / `GatewayHttpServer` | JSON → payload binário montado no gateway (`buildBinaryPayload`, `:217`); resposta decodificada para JSON | 1 de plataforma; 1 virtual por conexão | do gateway (`AtomicInteger`) |
| gRPC | 50051 / `GatewayGrpcServer` | corpo do stream = `Message` crua (sem prefixo DPB) | executor de virtual threads | do cliente, ou do gateway no fallback |

**UDP.** Buffer novo de 1024 B por pacote (`GatewayUdpServer.java:60`): o tratamento é assíncrono, reaproveitar causaria corrida. A thread de recepção só recebe, copia e despacha.

**TCP (porta multiplexada).** O papel da conexão é decidido pela **1ª mensagem** (`GatewayTcpServer.java:70-91`):

```java
Message firstMsg = channel.readMessage();
if (firstMsg.getType() == Message.Type.REGISTER) {
    registry.register(NodeType.fromString(new String(firstMsg.getPayload(), UTF_8)), channel);
    channel.writeMessage(new Message(Message.Type.REGISTER_ACK, firstMsg.getRequestId(), new byte[0]));
} else if (firstMsg.getType() == Message.Type.LEDGER_REQUEST) {
    handleInternalLedgerLoop(channel, firstMsg);   // authorizer -> ledger
} else {
    handleClientLoop(channel, firstMsg);           // cliente
}
```
*(trecho condensado de `:72-88`.)* UDP e TCP dividem o número 9090 porque o SO separa espaços de porta por transporte.

**HTTP.** Tradutor de protocolo: parser manual sobre `ServerSocket` (backlog 300, `SO_TIMEOUT` 15 s). Só `POST` (senão 405); `Content-Length` obrigatório; JSON extraído por regex (`:207-215`), sem biblioteca, só objetos planos. Uma requisição por conexão (`Connection: close`). Status: 200 (inclui `REJECTED`/`FAILED` no campo `status`), 400 (campo ausente ou qualquer `ERROR` do authorizer), 405, 503 (sem authorizer). `setSoTimeout(5000)` no canal do authorizer (`:156`) **nunca é revertido** e vale para os outros protocolos.

**gRPC sem classes geradas.** `proto/payment.proto` declara `payment.PaymentService/ProcessPaymentStream` (bidi streaming) mas está **fora do build**: sem `protobuf-java` nem `protoc`. O gateway monta um `MethodDescriptor<byte[], byte[]>` com marshaller pass-through (`GatewayGrpcServer.java:39-60`), então o tráfego **não é Protobuf**: gRPC serve só de transporte (HTTP/2, streams, controle de fluxo). Cliente gerado do `.proto` não interopera.

- `onNext` (`:72-112`) tenta `unmarshall` do corpo; se falhar (ex.: cliente mandou só o payload; 1º byte = 15, não é tipo válido) embrulha como `REQUEST` com `reqId` do gateway (`:88-92`). Aceita os dois estilos de cliente.
- Erros de negócio/roteamento vão como `Message ERROR` **no corpo**; status gRPC fica OK.
- Half-close: `onCompleted` só responde quando `clientFinished && activeRequests <= 0`, sob `streamLock` (`:114-147`). Como `onNext` é síncrono, é uma salvaguarda, não algo observável hoje.
- Concorrência vem de várias chamadas/streams HTTP/2 simultâneos, não de pipeline numa chamada.

## 5. Fluxo completo de um pagamento

```mermaid
sequenceDiagram
    autonumber
    participant C as Cliente
    participant G as Gateway
    participant A as Authorizer
    participant L as Ledger
    C->>G: REQUEST (UDP/TCP/gRPC) ou JSON (HTTP)
    G->>G: registry + round robin + channelLock
    G->>A: REQUEST (writeMessage)
    A->>A: Cartão, fingerprint, idempotência, MDR, Transaction PENDING
    A->>G: LEDGER_REQUEST (2ª conexão, requestId 0)
    G->>L: REQUEST (mesmo payload, channelLock + timeout 5 s)
    L->>L: SingularUpdateQueue: submit → worker → credit/refund
    L-->>G: RESPONSE (8 B: novo saldo)
    G-->>A: LEDGER_RESPONSE
    A->>A: tipo != ERROR → COMPLETED
    A-->>G: RESPONSE (fingerprint, status, líquido)
    G-->>C: Message RESPONSE (HTTP: JSON 200)
```

- **Estorno:** mesmo caminho; operação 1 no cliente, código 2 no ledger, que debita o líquido.
- **Inicialização:** authorizer/ledger conectam (`GATEWAY_HOST`/`GATEWAY_PORT`, padrão `localhost:9090`), enviam `REGISTER`, esperam `REGISTER_ACK`, entram no laço de leitura; em qualquer falha esperam 2 s e reconectam (sem backoff/jitter).
- **Erros:** sem authorizer → `ERROR "No authorizer instances available"` / 503. Cartão inválido ou duplicata → `ERROR` com a mensagem / 400. Ledger ausente ou timeout → authorizer grava `REJECTED`. Falha no canal authorizer↔gateway → `FAILED`.

## 6. Mecanismos críticos

### 6.1 Single Socket Channel (Joshi, Cap. 30)
**Implementação** (`SingleSocketChannel implements Closeable`, `SingleSocketChannel.java:13-88`): encapsula um `Socket` + `DataInputStream`/`DataOutputStream` + `Marshaller` + 3 `ReentrantLock` (`:14-20`). Dois construtores base: `(Socket, …)` para o lado que **aceita** e `(host, port)` para o lado que **conecta** (`new Socket(host, port)`, `:35-41`). Métodos: `writeMessage`, `readMessage`, `isConnected`, `close`, `getSocket`, `getLock`. A classe vive em `dpb-middleware` e é compartilhada pelos 3 módulos (ver seção 1).

**Onde é usado** (único tipo de conexão entre componentes; todas TCP, iniciadas pelo nó, e o gateway é sempre o servidor `accept` da 9090):

| Conexão | Cliente do socket (abre) | Servidor (aceita) | Criação |
|---|---|---|---|
| Authorizer → Gateway (registro + requisições) | Authorizer | Gateway | `authorizer/Main.java:35`; gateway embrulha o socket aceito em `GatewayTcpServer.java:72` e registra |
| Ledger → Gateway (registro + requisições) | Ledger | Gateway | `ledger/Main.java:49`; idem `:72` |
| Authorizer → Gateway (2ª conexão, só `LEDGER_REQUEST`) | Authorizer | Gateway | `PaymentService.getLedgerChannel` (`:31-41`, `:35`), sem `REGISTER`, fora do registry |

```
Authorizer ==conn1==> Gateway(9090) <==conn3== Ledger
Authorizer ==conn2==> Gateway(9090)  (LEDGER_REQUEST, o gateway repassa ao ledger pela conn3)
```
- **Authorizer não fala direto com o ledger:** vai pelo gateway (`handleInternalLedgerLoop`, `GatewayTcpServer.java:130-168`, que pega o canal do ledger no registry e converte `LEDGER_REQUEST`→`REQUEST`). O ledger não abre porta alguma.
- Após `REGISTER_ACK`, o **mesmo** socket serve para o gateway enviar `REQUEST`/`HEARTBEAT`; o nó só lê e responde.
- **Clientes externos não usam a classe:** `scripts/unidade2/pay.py` usa `socket` cru (UDP e TCP); HTTP e gRPC usam seus próprios clientes. O gateway só embrulha o socket aceito (cliente TCP, `handleClientLoop`, `:93-128`) com `SingleSocketChannel`; nos outros protocolos o canal usado é sempre o do **nó** escolhido no registry.
- `GatewayNodeListener` também instancia o canal, mas é legado e não é usado.

Uma conexão TCP persistente por par de nós (`SingleSocketChannel`): evita handshake por requisição, `TIME_WAIT` e esgotamento de portas efêmeras; "1 conexão = 1 nó", então a queda do canal é o sinal de falha. Opções: `setTcpNoDelay(true)` (mensagens pequenas), `setKeepAlive(true)` (rede de segurança, intervalo do SO), `setSoTimeout(0)` (nós ociosos não podem cair; timeout é por requisição).

Três `ReentrantLock`:

| Lock | Garante |
|---|---|
| `writeLock` | quadro escrito inteiro (`writeInt` + `write` atômicos) |
| `readLock` | quadro lido inteiro |
| `channelLock` (`getLock()`) | a conversa inteira pedido→resposta; sem ele, 2 threads trocariam as respostas |

`dpb-gateway/.../server/GatewayUdpServer.java:97-106` (mesmo padrão em TCP, HTTP e gRPC)
```java
chosenChannel.getLock().lock();
try {
    chosenChannel.writeMessage(request);
    response = chosenChannel.readMessage();
    while (response != null && response.getType() == Message.Type.HEARTBEAT_ACK) {
        response = chosenChannel.readMessage();
    }
} finally {
    chosenChannel.getLock().unlock();
}
```
Efeito: stop-and-wait, no máximo 1 requisição em voo por nó. Vazão por authorizer ≈ 1/R; o excedente estaciona no `channelLock`. O heartbeat só usa `writeLock`, então não espera requisição em voo. `isConnected()` só reflete o estado **local**: queda do par só aparece em I/O.

**GoF:** nenhum clássico. Padrão real: Single-Socket Channel (Joshi, Cap. 30), com travas no estilo Monitor Object. Escolhido porque TCP já dá ordem e confiabilidade; encapsular socket + enquadramento + locks numa classe evita repetir esse código nos 3 módulos e nos 4 servidores do gateway.

### 6.2 Service Registry e auto-registro (Richardson)
`ServiceRegistry`: `ConcurrentHashMap<NodeType, CopyOnWriteArrayList<SingleSocketChannel>>` (leitura a cada requisição, escrita rara; iteração por snapshot sem lock). Self-Registration + Server-side Discovery: o gateway escolhe a instância.

- `LEDGER`: novo registro fecha e remove **todos** os anteriores (stateful e único; dois ativos teriam saldos divergentes).
- `AUTHORIZER`: substitui canal do **mesmo IP remoto** (reconexão sobrescreve conexão morta; efeito colateral: 2 authorizers na mesma máquina se substituem).
- `getChannels` poda canais desconectados. Código em `ServiceRegistry.java:22-41`.

### 6.3 Load balancer
**Implementação.** Interface `LoadBalancer` com 1 método, `SingleSocketChannel choose(List<SingleSocketChannel>)` (`LoadBalancer.java:6-7`); `RoundRobinLoadBalancer` guarda um `AtomicInteger index` (`:9`) e devolve `channels.get(Math.abs(index.getAndIncrement() % channels.size()))` (`:16-17`); lista vazia lança `IllegalStateException` (`:13-15`). `abs` sobre o **resto** (não sobre o contador) evita `abs(MIN_VALUE)` no overflow; `AtomicInteger` é lock-free.

- **Quem cria/injeta:** `gateway/Main.java:28` instancia **uma só** (tipo declarado `LoadBalancer`) e passa por construtor a UDP, TCP, HTTP e gRPC: o contador é global entre protocolos.
- **Quem chama `choose`:** os 4 servidores, após `registry.getChannels(AUTHORIZER)`: `GatewayUdpServer.java:94`, `GatewayTcpServer.java:104`, `GatewayHttpServer.java:152`, `GatewayGrpcServer.java:86`.
- `size()` e `get(i)` são 2 leituras da lista viva: um `unregister` entre elas pode gerar `IndexOutOfBoundsException`. Sem consciência de carga.

**GoF: Strategy.** Escolhido para trocar a política de seleção (menos conexões, hash por MID) criando uma classe e mudando 1 linha em `Main`, sem tocar nos 4 servidores, que dependem só da interface. Só authorizers são balanceados: o ledger não, pois balancear dois ledgers com saldos independentes divergiria o estado; usa `ledgers.get(size - 1)` (`GatewayTcpServer.java:140`). Escalar o ledger exigiria sharding por MID.

### 6.4 Heartbeat Monitor (Joshi, Cap. 7), sem ACK
**Implementação.** `HeartbeatMonitor implements Runnable` com campos `registry`, `intervalMs`, `running` (`AtomicBoolean`) e `monitorThread` (`HeartbeatMonitor.java:14-17`). Criado em `gateway/Main.java:30-31` (`new HeartbeatMonitor(registry, 3000)` + `start()`), com a mesma `ServiceRegistry` dos servidores.

- `start()` (`:24-31`): `compareAndSet(false, true)` (idempotente) cria a thread **daemon** `HeartbeatMonitorThread`. `stop()` (`:33-38`) zera `running` e interrompe; é chamado no shutdown hook.
- Laço (`:41-61`): `Thread.sleep(intervalMs)` → `registry.getAllChannels()` (poda desconectados) → `writeMessage(HEARTBEAT, requestId 0, payload vazio)` em cada canal; `IOException` → `registry.unregister(channel, causa)` (remove do registry e fecha o socket). Só usa `writeLock`, nunca `channelLock`.
- É a **única** interação com o registry: não há callback nem observadores. Os nós **leem e ignoram**; ninguém responde `HEARTBEAT_ACK`. Logo a detecção depende de a **escrita falhar**, não de relógio de último sinal:

| Cenário | Detecção |
|---|---|
| Processo do nó morre (FIN/RST) | 1ª escrita entra no buffer, 2ª falha: ~3-6 s |
| Queda silenciosa de rede/máquina | só após `tcp_retries2` ou keep-alive do SO: minutos |

Leituras de resposta em UDP/TCP/gRPC usam `SO_TIMEOUT` 0: thread presa segura o `channelLock` e o round robin segue enviando ao nó morto.

**GoF:** nenhum clássico (o `HeartbeatMonitor` chamando `registry.unregister` é um Observer degenerado, sem lista de observadores; não o contei como padrão). Padrão real: HeartBeat (Joshi, Cap. 7) rodando como laço periódico dedicado. Escolhido para detectar nós mortos sem esperar a próxima requisição de cliente; `Thread` + `sleep` basta, sem `ScheduledExecutorService`.

### 6.5 Singular Update Queue (Joshi, Cap. 13)
Toda mutação de saldo passa por uma fila e **1 worker de plataforma daemon**. Produtor/consumidor:

- **Produtor:** laço de leitura do ledger (thread `main`, `ledger/Main.java:59-66`) → `receiverPool.submit(() -> updateQueue.submit(msg, channel))` numa virtual thread (`:64`) → `queue.offer(new UpdateTask(...))` (`SingularUpdateQueue.java:40-42`, não bloqueante, devolve `boolean`).
- **Tarefa:** `record UpdateTask(Message request, SingleSocketChannel channel)` (`:17`): o pedido e para quem responder.
- **Consumidor:** `start()` (`:32-38`) usa `compareAndSet` para impedir 2º worker e cria `SingularUpdateQueueWorker` (daemon) rodando `processQueue`; `close()` zera `running` e interrompe. Criada e iniciada em `ledger/Main.java:41-42`.
- **Por que `ArrayBlockingQueue`** (`:25`, capacidade 10000 em `:29`): FIFO (ordem de chegada = ordem de aplicação); **limitada**, array pré-alocado (memória previsível; `LinkedBlockingQueue` ilimitada poderia esgotá-la); `take()` bloqueia o worker sem gastar CPU nem polling; com 1 consumidor 1 lock basta (sem Disruptor).
- Resultado: ordem total, zero lock de domínio, sem deadlock; abre caminho para WAL.

`dpb-ledger/.../queue/SingularUpdateQueue.java:44-60` (condensado)
```java
while (running.get()) {
    UpdateTask task = queue.take();
    Message response = invoker.invoke(task.request()); // @OnMessage -> LedgerController.handleOperation
    if (task.channel().isConnected()) task.channel().writeMessage(response);
}
```
*(O `Invoker` do `dpb-middleware` converte o retorno em `RESPONSE` e exceções em `ERROR` com a mensagem da causa.)* `offer` com retorno ignorado: fila cheia descarta sem resposta (Joshi recomenda `put`/backpressure). Na prática a fila quase não acumula, pois stop-and-wait dá no máximo 1 requisição em voo.

**GoF:** Command, só informal: `UpdateTask` reifica o pedido para executar depois, mas é só dados, sem `execute()` (mais próximo de um *Command Message*). Padrão real: Singular Update Queue (Joshi, Cap. 13) = Producer-Consumer com 1 consumidor. Escolhido para serializar escritas sem lock de domínio.

### 6.6 Timeouts

| Valor | Onde |
|---|---|
| 3000 ms | ciclo do heartbeat |
| 2000 ms | reconexão dos nós (intervalo fixo) |
| 5000 ms | espera do ledger (`GatewayTcpServer`) e do authorizer no HTTP (persiste no canal) |
| 15000 ms | `SO_TIMEOUT` do cliente HTTP |
| 0 (infinito) | padrão do `SingleSocketChannel` |
| 65536 B / 1024 B | frame máximo / datagrama UDP |

Resposta que chega após timeout fica no fluxo e é lida como resposta da **próxima** requisição (só o caminho TCP mitiga: desregistra e fecha o canal).

## 7. Modelo de threads

**Virtual Threads só no Gateway** (e no `receiverPool` do ledger): cada requisição passa quase todo o tempo esperando I/O e o número de simultâneas excede os núcleos. `Executors.newVirtualThreadPerTaskExecutor()`, sem pool a dimensionar. Laços permanentes e únicos (`accept`, `receive`, heartbeat, worker do ledger) são threads de plataforma nomeadas.

**`ReentrantLock` em vez de `synchronized` (pinning).** No Java 21, bloquear dentro de `synchronized` **fixa** a thread virtual na carrier e o escalonador não compensa: poucos authorizers lentos esgotariam as carriers e paralisariam o gateway todo. Como há I/O de rede **dentro** do `channelLock`, os 3 locks do canal são `ReentrantLock`, que estaciona a thread virtual sem prender a carrier. Único `synchronized` do código: `streamLock` do gRPC (`StreamObserver` não é thread-safe; seção curta, sem I/O).

| Componente | Threads |
|---|---|
| Gateway | `main` só monta e retorna; aceitadoras não daemon (`GatewayUdp/Tcp/HttpServerThread`); `HeartbeatMonitorThread` daemon; virtual por datagrama/conexão/callback gRPC; event loops Netty |
| Authorizer | **só a thread `main`**, 1 requisição por vez |
| Ledger | `main` (lê socket) + virtuais (só `submit`) + `SingularUpdateQueueWorker` (único que altera saldo e escreve a resposta) |

- **Authorizer single-thread:** coerente com stop-and-wait (gateway só manda a próxima após a resposta). O check-then-act da idempotência (`find` + `save`) só é seguro por isso. `ledgerChannelLock` é adquirido em `PaymentService.java:83` e de novo em `getLedgerChannel` (`:32`) na mesma thread: reentrância **necessária**.
- **Ledger:** leitura e escrita do mesmo canal ocorrem em threads distintas, justificando `readLock`/`writeLock` separados.
- Escala: o gateway aceita carga limitada só por memória, mas processa no máximo N em voo (N = authorizers); vazão ≈ N/R.
- Contadores: `AtomicInteger` (round robin, `requestId` HTTP/gRPC), `AtomicBoolean` com `compareAndSet` para `start()` idempotente, `volatile Status`.

### 7.1 Servidores multiprotocolo concorrentes (gateway)
`gateway/Main.java:30-47` chama `start()` de heartbeat, UDP, TCP, HTTP e gRPC em sequência e **retorna**; o JVM continua vivo pelas aceitadoras não daemon. Os 5 rodam ao mesmo tempo e compartilham a **mesma** `ServiceRegistry` e o **mesmo** `LoadBalancer` (`:27-28`, injetados por construtor). O registro dos nós (`REGISTER`) é aceito pelo **`GatewayTcpServer` na 9090** (`handleConnection`, `GatewayTcpServer.java:70-91`), junto com clientes TCP e o tráfego interno de ledger.

| Thread | Criada por | Faz | Tipo |
|---|---|---|---|
| `GatewayUdpServerThread` | `GatewayUdpServer.start` (`:41`) | `receive` na 9090 UDP, 1 virtual por datagrama (`workerPool`, `:31`, `:69`) | plataforma |
| `GatewayTcpServerThread` | `GatewayTcpServer.start` (`:39`) | `accept` na 9090 TCP; 1 virtual por conexão: registro, cliente ou ledger (`:28`, `:61`) | plataforma |
| `GatewayHttpServerThread` | `GatewayHttpServer.start` (`:43`) | `accept` na 8080; 1 virtual por conexão (`:33`, `:66`) | plataforma |
| Netty event loops | `ServerBuilder.forPort(...).start()` (`GatewayGrpcServer.java:153-157`) | accept e I/O HTTP/2; callbacks rodam no executor de virtuais passado ao builder | plataforma + virtual |
| `HeartbeatMonitorThread` | `HeartbeatMonitor.start` | `HEARTBEAT` a cada 3 s | plataforma, daemon |
| virtuais por requisição/conexão | `Executors.newVirtualThreadPerTaskExecutor()` de cada servidor | `getChannels` → `choose` → `channelLock` → write/read → responde | virtual |

- Cada servidor tem seu **próprio** executor de virtuais; as aceitadoras só aceitam e despacham, então um cliente lento não bloqueia o `accept`.
- Pontos de encontro entre protocolos: `ServiceRegistry` (`CopyOnWriteArrayList`, leitura sem lock), contador do round robin (`AtomicInteger`) e o `channelLock` do authorizer escolhido. UDP, TCP, HTTP e gRPC que caírem no mesmo authorizer se enfileiram nesse `ReentrantLock`; as virtuais estacionam sem prender a carrier.
- Uma conexão TCP de cliente é 1 virtual em laço (requisições sequenciais por cliente); datagramas UDP são independentes.
- Falha ao subir o gRPC só loga (`Main.java:43-47`); `shutdown hook` encerra todos (`:49-55`).

**GoF:** Adapter nos servidores HTTP e gRPC (a interface muda: JSON/stream → `Message` interna), escolhido para os nós falarem 1 só protocolo; Proxy remoto (aproximado) em UDP e TCP, que repassam a `Message` quase inalterada. Nos demais pontos, nenhum GoF clássico: o desenho de threads é plataforma por laço de aceitação + thread virtual por tarefa, o que combina com I/O bloqueante e dispensa pools dimensionados. Injeção por construtor (`Main`) liga os 4 servidores às instâncias compartilhadas.

## 8. Padrões de sistemas distribuídos

- **Single-Socket Channel** (Joshi, Cap. 30): `SingleSocketChannel`; estendido com `channelLock`.
- **Singular Update Queue** (Joshi, Cap. 13): `SingularUpdateQueue`; difere ao usar `offer` e responder pelo canal.
- **HeartBeat** (Joshi, Cap. 7): parcial, unidirecional e sem prazo.
- **Idempotent Receiver** (Joshi, Cap. 15): chave derivada do conteúdo, duplicata rejeitada (não devolve o resultado original), armazenamento local por instância.
- **Self Registration + Service Registry + Server-side Discovery** (Richardson): `ServiceRegistry`.
- **API Gateway / Message Router com tradução de protocolo** (Richardson; Hohpe e Woolf): nós falam um protocolo interno; a diversidade fica na borda.
- **Load Balancing round robin** e **Stateless vs Stateful** (ledger como único escritor): evita coordenação distribuída, ao custo de SPOF.
- **Request-Response síncrono (stop-and-wait)**: alternativa consciente ao Request Pipeline (Joshi, Cap. 32).
- **Length-prefixed framing** e **reconnect com intervalo fixo**.

## 9. Padrões GoF e correlatos

| Padrão | Classe | Por quê |
|---|---|---|
| Strategy | `LoadBalancer` / `RoundRobinLoadBalancer` | trocar política sem tocar nos 4 servidores |
| Adapter | `GatewayHttpServer`, `GatewayGrpcServer` | nós falam 1 só protocolo interno (`Message`) |
| Proxy remoto (aprox.) | `GatewayUdpServer`, `GatewayTcpServer` (rota de cliente) | repassa a `Message` quase inalterada ao nó |
| Facade | Gateway; `PaymentController` | cliente vê 1 endpoint sobre vários nós |
| Observer | `StreamObserver` (gRPC, de terceiros) | callbacks assíncronos do gRPC; o `HeartbeatMonitor` não conta (6.4) |
| Command (informal) | `UpdateTask` | reifica o pedido para a fila; só dados, sem `execute()` (6.5) |
| State (simplificado) | `Transaction.Status` + `isFinished()` | guarda de estado terminal sem objetos de estado |
| Static Factory Method | `Message.Type.from`, `Status.fromCode`, `*DTO.fromBytes` | construção nomeada com validação |
| Builder (de terceiros) | `MethodDescriptor.newBuilder` | uso de API do gRPC |
| Repository / DTO / Value Object | `*Repository`, `*DTO`, `Message` | trocar storage; `record`s imutáveis, seguros entre threads sem lock |
| Injeção por construtor | `Main` de cada módulo | composition root manual, sem framework |

Sem GoF clássico (padrão real, não GoF): `SingleSocketChannel` (Single-Socket Channel), `HeartbeatMonitor` (HeartBeat), `SingularUpdateQueue` (Producer-Consumer), servidores concorrentes (acceptor + virtual thread por tarefa).

## 10. Limitações conhecidas

1. **Falha de infra do ledger vira `REJECTED`:** o gateway agora repassa o `ERROR` do ledger como `ERROR` (`GatewayTcpServer.java:152-153`), então lojista inexistente ou saldo insuficiente no estorno dão `REJECTED`. Mas o próprio gateway também responde `ERROR` quando o ledger está ausente ou cai (`:138`, `:161`), e o authorizer não distingue: falha de infra vira `REJECTED` em vez de `FAILED` (`PaymentService.java:99-105`).
2. **Idempotência local por instância:** com round robin a duplicata pode cair em outro authorizer e creditar duas vezes.
3. **Fingerprint sem operação nem expiração:** estorno igual ao pagamento é recusado; compra repetida legítima e transação `FAILED` bloqueiam a chave para sempre.
4. **Fila cheia descarta em silêncio:** `submit` usa `offer` e ignora o retorno (`ledger/Main.java:64`); o gateway espera 5 s e desregistra o ledger.
5. **Detecção de falha sem prazo:** heartbeat sem ACK/`last-seen` e `SO_TIMEOUT` 0; queda silenciosa leva minutos, e UDP/HTTP/gRPC não desregistram nó em erro.
6. **Ledger é SPOF stateful em memória:** ao reiniciar, saldos e transações voltam ao estado inicial (evolução: WAL alimentado pela fila + Replicated Log, ou banco transacional).
