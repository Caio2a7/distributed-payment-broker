# dpb-middleware: guia de estudo

Este guia tem duas partes:

- **Parte 1 (teoria):** o que é um middleware segundo *Remoting Patterns* (Völter, Kircher, Zdun, 2004), seus componentes e os tipos de arquitetura que existem.
- **Parte 2 (o DPB):** como cada componente foi feito no projeto, qual arquitetura foi escolhida, por quê e em quais arquivos está.

Atalho para a dúvida mais comum: quem recebe a requisição no servidor é o **SRH** (*Server Request Handler*). A ordem no servidor é:

```
rede -> Server Request Handler -> Invoker -> (Marshaller desempacota os argumentos) -> Remote Object
```

No cliente, o caminho é o espelho:

```
aplicação -> Client Proxy -> Requestor -> (Marshaller empacota) -> Client Request Handler -> rede
```

---

# Parte 1: teoria

## 1. O que é um middleware

O livro define middleware como a camada de software que fica **entre a aplicação e o sistema operacional/rede** e oferece uma abstração de programação de mais alto nível. O objetivo é que o programador chame um método remoto quase como chama um local, sem lidar com sockets, bytes, endereços ou threads.

Para isso, o middleware resolve os problemas que toda chamada remota tem:

| Problema | Quem resolve (padrão do livro) |
|---|---|
| Como o cliente chama algo que não está no seu processo? | Client Proxy + Requestor |
| Como transformar objetos em bytes e de volta? | Marshaller |
| Como enviar e receber bytes pela rede? | Client/Server Request Handler |
| Como encontrar o objeto e o método certo no servidor? | Invoker |
| Como identificar e localizar objetos remotos? | Object Id, Absolute Object Reference, Lookup |
| Quando criar e destruir os objetos do servidor? | Padrões de ciclo de vida |
| Como avisar o cliente de falhas da rede ou do servidor? | Remoting Error |
| Como estender sem mexer no núcleo? | Interceptor, Invocation Context, Protocol Plug-In |
| Como não bloquear o cliente? | Padrões de assincronia |

O livro trata do middleware **orientado a objetos distribuídos** (como CORBA, Java RMI e .NET Remoting), e a arquitetura base dele é o padrão **Broker** (POSA vol. 1): um intermediário que esconde a localização dos objetos e repassa as invocações.

## 2. Camadas

O livro organiza os padrões em camadas. Cada camada só conversa com a de baixo:

```
┌─────────────────────────── CLIENTE ───────────────────────────┐   ┌─────────────────────────── SERVIDOR ──────────────────────────┐
│ Aplicação           código que chama ledger.credit(...)       │   │ Remote Object      o objeto que executa de verdade             │
│ Invocação           Client Proxy, Requestor, Marshaller       │   │ Invocação          Invoker, Marshaller, ciclo de vida          │
│ Requisição          Client Request Handler                    │   │ Requisição         Server Request Handler                      │
│ Comunicação         sockets do SO (TCP, UDP, HTTP...)         │──>│ Comunicação        sockets do SO                               │
└───────────────────────────────────────────────────────────────┘   └───────────────────────────────────────────────────────────────┘
```

## 3. Componentes básicos (Basic Remoting Patterns)

| Componente | Lado | O que faz | Analogia |
|---|---|---|---|
| **Remote Object** | servidor | o objeto com a lógica de negócio, que pode ser chamado de outro processo | o funcionário que faz o trabalho |
| **Client Proxy** | cliente | objeto local com a **mesma interface** do remoto; cada chamada vira uma invocação remota | o atendente que finge ser o funcionário |
| **Requestor** | cliente | monta a invocação (objeto, método, argumentos), manda empacotar e enviar, espera a resposta | quem preenche o formulário e o despacha |
| **Marshaller** | os dois | converte invocação e argumentos em bytes (*marshalling*) e de volta (*unmarshalling*) | o tradutor |
| **Client Request Handler** | cliente | gerencia conexões, envia os bytes, recebe a resposta e entrega ao Requestor certo | o correio de saída |
| **Server Request Handler** | servidor | escuta a porta, recebe os bytes, entrega ao Invoker, devolve a resposta; cuida das threads | a recepção |
| **Invoker** | servidor | descobre o objeto e o método pedidos, desempacota os argumentos, chama o método, empacota o retorno | o gerente que encaminha a tarefa |
| **Interface Description** | os dois | contrato das operações que o objeto oferece (IDL no CORBA, interface Java no RMI) | o cardápio |
| **Remoting Error** | os dois | erro próprio da distribuição (rede caiu, objeto não existe), separado do erro de negócio | o aviso de "serviço indisponível" |

### Os outros grupos de padrões

| Grupo | Padrões | Pergunta que responde |
|---|---|---|
| Identificação | **Object Id** (nome único no servidor), **Absolute Object Reference** (endereço completo: host + porta + id), **Lookup** (serviço de nomes: nome -> referência) | "Como acho o objeto?" |
| Ciclo de vida | **Static Instance** (uma instância fixa), **Per-Request Instance** (uma nova por chamada), **Client-Dependent Instance** (uma por cliente), **Lazy Acquisition** (cria só no primeiro uso), **Pooling** (reaproveita instâncias prontas), **Leasing** (a reserva vence se não renovar), **Passivation** (tira da memória e guarda em disco) | "Quando crio e destruo o objeto?" |
| Extensão | **Invocation Interceptor** (código antes e depois de toda chamada), **Invocation Context** (dados extras que viajam junto, como traceId e usuário), **Protocol Plug-In** (trocar ou somar protocolos de transporte) | "Como estendo sem mexer no núcleo?" |
| Assincronia | **Fire and Forget** (envia e esquece), **Sync with Server** (espera só a confirmação de recebimento), **Poll Object** (recebe um "ticket" para consultar depois), **Result Callback** (o middleware chama você quando o resultado chega) | "Como não ficar bloqueado?" |
| Infraestrutura estendida | Lifecycle Manager, Configuration Group, Local Object, QoS Observer, **Location Forwarder** (repassa a chamada para onde o objeto está) | "Como gerencio tudo isso?" |

## 4. Quem chama quem (fluxo clássico do livro)

```mermaid
sequenceDiagram
    autonumber
    participant App as Aplicação cliente
    participant CP as Client Proxy
    participant R as Requestor
    participant M1 as Marshaller (cliente)
    participant CRH as Client Request Handler
    participant SRH as Server Request Handler
    participant I as Invoker
    participant M2 as Marshaller (servidor)
    participant RO as Remote Object

    App->>CP: soma(2, 3)
    CP->>R: invoke("calc", "soma", [2, 3])
    R->>M1: marshal(invocação)
    M1-->>R: bytes
    R->>CRH: send(bytes)
    CRH->>SRH: bytes pela rede
    SRH->>I: invoke(bytes)
    I->>M2: unmarshal(bytes)
    M2-->>I: objectId, método, args
    I->>RO: soma(2, 3)
    RO-->>I: 5
    I->>M2: marshal(5)
    I-->>SRH: bytes da resposta
    SRH-->>CRH: bytes pela rede
    CRH-->>R: bytes
    R->>M1: unmarshal
    R-->>CP: 5
    CP-->>App: 5
```

## 5. Tipos de arquitetura (comparativo)

"Arquitetura de middleware" pode ser analisada em vários eixos. O professor pode perguntar qualquer um, então cada eixo tem sua tabela.

### 5.1 Estilo de comunicação (o modelo de programação que o middleware oferece)

| Estilo | Abstração | Síncrono? | Acoplamento no tempo¹ | Acoplamento no espaço² | Exemplos | Bom para | Ruim para |
|---|---|---|---|---|---|---|---|
| **RPC** | chamar um *procedimento* remoto | sim | alto | alto | Sun RPC, gRPC, Thrift | chamadas entre serviços, baixa latência | sistemas que precisam tolerar o servidor fora do ar |
| **Objetos distribuídos (RMI/DOM)** | chamar um *método de um objeto* remoto, que tem identidade, estado e ciclo de vida | sim (com variantes assíncronas) | alto | alto | CORBA, Java RMI, .NET Remoting | modelar domínio com objetos, sessões por cliente | internet aberta (firewalls, heterogeneidade) |
| **MOM, fila ponto a ponto** | *enviar mensagem* para uma fila; um consumidor retira | não | baixo (a fila guarda) | médio (conhece a fila) | JMS, RabbitMQ, Amazon SQS | trabalho em segundo plano, absorver picos | resposta imediata ao usuário |
| **Publish/Subscribe (eventos)** | *publicar evento* num tópico; todos os assinantes recebem | não | baixo | baixo (não conhece quem assina) | Kafka, MQTT, Google Pub/Sub | notificações, integração entre muitos sistemas | fluxo pedido-resposta, ordem global |
| **Espaço de tuplas / memória compartilhada** | escrever e ler tuplas num espaço comum | não | baixo | baixo | Linda, JavaSpaces | coordenação, paralelismo | alto volume, consistência forte |
| **Web services SOAP / SOA + ESB** | operação descrita em WSDL, mensagem XML, barramento central | sim ou não | médio | médio | SOAP, Apache ServiceMix | integração corporativa com contrato formal | simplicidade, desempenho |
| **REST** | manipular *recursos* com os verbos HTTP | sim | alto | médio | APIs web, Spring MVC | APIs públicas, navegador, teste com curl | chamadas muito frequentes e pequenas (texto pesa) |
| **Monitor de transações (TP Monitor)** | transações distribuídas sobre vários recursos | sim | alto | alto | CICS, Tuxedo | bancos, transações ACID | escala na nuvem |
| **Componentes / contêiner** | componentes gerenciados por um contêiner (ciclo de vida, transação, segurança) | sim | alto | alto | EJB, CCM, Spring | aplicações corporativas | leveza |

¹ Acoplamento no tempo: os dois lados precisam estar vivos ao mesmo tempo?
² Acoplamento no espaço: o emissor precisa saber quem é ou onde está o receptor?

### 5.2 Modelo arquitetural do sistema (aula de Introdução a SD)

| Modelo | Como funciona | Prós | Contras |
|---|---|---|---|
| **Cliente-servidor** | clientes pedem, servidor responde; um servidor pode ser cliente de outro | simples, controle central | servidor é gargalo e ponto único de falha |
| **Multicamadas (n-tier)** | apresentação, lógica e dados em processos separados | separação de responsabilidades | mais saltos de rede |
| **Peer-to-peer** | todos são cliente e servidor ao mesmo tempo | sem ponto central, escala com os pares | difícil de coordenar e de proteger |
| **Publish/Subscribe** | produtores e consumidores ligados por eventos | desacoplado | difícil de depurar, entrega eventual |
| **Broker** | um intermediário localiza o destino e repassa | transparência de localização | intermediário é gargalo se for indireto |
| **Microsserviços + API Gateway** | serviços pequenos, porta de entrada única | deploy e escala independentes | complexidade operacional |

### 5.3 Topologia do broker

| Variante | Como funciona | Exemplos | Prós | Contras |
|---|---|---|---|---|
| **Broker direto** | cliente pergunta ao Lookup onde está o objeto e depois fala **direto** com o servidor | Java RMI (registry), CORBA com IOR | sem salto extra depois da descoberta | servidores precisam estar acessíveis ao cliente |
| **Broker indireto (hub/estrela)** | **toda** chamada passa pelo intermediário, que repassa | API Gateway, ESB, Location Forwarder | cliente conhece um só endereço; servidores escondidos | salto extra; intermediário é ponto único de falha |
| **Trader** | cliente pede um serviço por *propriedades* ("quero quem calcula taxa"), não por nome | CORBA Trading Service | descoberta flexível | complexo |

Na descoberta de serviços (Richardson, *Microservices Patterns*), o equivalente é: **descoberta do lado do cliente** (cliente consulta o registro e escolhe a instância) contra **descoberta do lado do servidor** (um roteador consulta o registro por ele). O registro pode ser alimentado por **auto-registro** (o serviço se anuncia) ou por **registro por terceiro** (alguém observa e registra).

### 5.4 Concorrência no servidor (como o Server Request Handler usa threads)

| Modelo | Como funciona | Prós | Contras |
|---|---|---|---|
| **Iterativo** | uma requisição por vez | trivial | não escala |
| **Thread por requisição** | uma thread nova para cada requisição | simples | criar threads de SO é caro (resolvido com threads virtuais) |
| **Thread por conexão** | uma thread fica dona de cada conexão | simples com conexões longas | muitas conexões = muitas threads |
| **Pool de threads** | N threads fixas atendem uma fila | limita recursos | fila cresce se N for pequeno |
| **Reactor (event loop)** | uma thread espera eventos de vários sockets (select/epoll) e despacha | milhares de conexões com poucas threads | código não pode bloquear |
| **Half-Sync/Half-Async** | camada assíncrona lê a rede; camada síncrona executa a lógica | junta o melhor dos dois | mais peças |
| **Leader/Followers** | threads se revezam como "líder" que espera o próximo evento | sem troca de contexto entre fila e worker | complexo |
| **Singular Update Queue** (Joshi) | uma única thread aplica as alterações de estado, em ordem, vindas de uma fila | estado sem locks, ordem garantida | vazão limitada a uma thread |

### 5.5 Modo de invocação

| Modo | Cliente espera? | Recebe resultado? | Garantia de entrega |
|---|---|---|---|
| Síncrono (padrão) | até o resultado | sim | sabe se deu certo ou errado |
| Fire and Forget | não | não | nenhuma |
| Sync with Server | até o servidor confirmar recebimento | não | sabe que chegou, não que executou |
| Poll Object | não; consulta depois | sim, quando consultar | sabe se deu certo ou errado |
| Result Callback | não; é avisado | sim, no callback | sabe se deu certo ou errado |

### 5.6 Formato de marshalling

| Formato | Tipo | Autodescritivo? | Tamanho | Exemplo |
|---|---|---|---|---|
| Java Serialization | binário | sim (leva nomes de classe) | grande, e inseguro com dado externo | Java RMI |
| XML | texto | sim | muito grande | SOAP |
| JSON | texto | sim (nomes dos campos) | médio | REST |
| Protocol Buffers / Thrift | binário | não (precisa do `.proto`) | pequeno | gRPC |
| Binário próprio posicional | binário | não (precisa da assinatura) | mínimo | CORBA CDR, o binário do DPB |

### 5.7 Transporte

| Protocolo | Conexão | Ordem e entrega | Mensagem | Uso típico |
|---|---|---|---|---|
| TCP | sim | garantidas | fluxo de bytes: precisa de *framing* (ex.: prefixo de tamanho) | ligações longas entre serviços |
| UDP | não | nenhuma | datagrama (limite de tamanho) | baixa latência, perda tolerável |
| HTTP/1.1 | sobre TCP | garantidas | pedido-resposta com cabeçalhos | web, APIs, testes |
| HTTP/2 (gRPC) | sobre TCP | garantidas | vários fluxos multiplexados numa conexão | streaming, RPC |

---

# Parte 2: o DPB

## 6. Visão geral

```
                   cliente (curl, JMeter, pay.py)
                          │ HTTP :8080 | TCP :9090 | UDP :9090 | gRPC :50051
                          v
               ┌──────────────────────────────┐
               │ dpb-broker = Broker central  │  sem objetos próprios
               │  plug-ins + Lookup           │  só localiza e repassa
               └──────────────┬───────────────┘
                              │ 1 conexão TCP por nó, multiplexada, com lease
              ┌───────────────┴────────────────┐
              v                                v
   ┌─────────────────────────┐      ┌──────────────────────────────┐
   │ Authorizer = Broker     │      │ Ledger = Broker              │
   │  payments  [POOLED 32]  │      │  ledger    [STATIC]          │
   │  fees      [PER_REQUEST]│      │            Singular Upd. Q.  │
   │                         │      │  statement [CLIENT_DEPENDENT]│
   └─────────────────────────┘      └──────────────────────────────┘
```

**Ideia central:** os três processos rodam **a mesma classe `Broker`**. O que muda é o que cada um registra:

| Processo | O que registra | Arquivo |
|---|---|---|
| Broker central | 4 plug-ins (HTTP, TCP, UDP, gRPC) e um interceptor; nenhum objeto | `dpb-broker/src/main/java/br/ufrn/dpb/broker/Main.java:24` |
| Authorizer | objetos `payments` e `fees`; um Client Proxy do `ledger`; conecta ao broker central | `dpb-authorizer/src/main/java/br/ufrn/dpb/authorizer/Main.java:25` |
| Ledger | objetos `ledger` (na Singular Update Queue) e `statement`; conecta ao broker central | `dpb-ledger/src/main/java/br/ufrn/dpb/ledger/Main.java:33` |

## 7. Mapa: padrão do livro -> classe do DPB

Abaixo, `M/` = `dpb-middleware/src/main/java/br/ufrn/dpb/middleware/`.

```mermaid
flowchart LR
    subgraph Cliente["Lado cliente (dentro do Authorizer)"]
        LC["LedgerClient<br/>Interface Description"] --> PX["Requestor.proxy()<br/>Client Proxy"]
        PX --> RQ["Requestor<br/>Requestor"]
    end
    subgraph Nucleo["Núcleo (em todo processo)"]
        BR["Broker.dispatch()<br/>Broker"] --> IC["InvocationInterceptor<br/>Invocation Interceptor"]
        IC --> RT{"Broker.route()"}
        RT -- "objeto local" --> IV["Invoker<br/>Invoker"]
        RT -- "objeto remoto" --> LK["Lookup<br/>Lookup + Leasing"]
        IV --> IM["InstanceManager<br/>ciclo de vida"]
        IM --> RO["@RemoteObject<br/>Remote Object"]
    end
    subgraph Rede["Transporte"]
        CN["Connection<br/>Client Request Handler"] --> SC["SingleSocketChannel<br/>framing TCP"]
        PL["HttpPlugin / TcpPlugin /<br/>UdpPlugin / GrpcPlugin<br/>Server Request Handler"]
    end
    RQ --> BR
    LK --> CN
    PL --> BR
    MS["Marshaller, BinaryCodec, JsonCodec<br/>Marshaller"] -. usado por .-> CN
    MS -. usado por .-> PL
    MS -. usado por .-> IV
```

A diferença para o desenho do livro: no livro o Requestor fala direto com o Client Request Handler. No DPB, **tudo passa pelo `Broker.dispatch`**, que decide se a chamada é local ou remota. Assim o mesmo código atende o broker central (só repassa) e os nós (executam).

## 8. Componente a componente

Cada item diz: qual padrão ou arquitetura, como funciona, por que essa escolha e onde está.

### 8.1 Broker (núcleo)

- **Arquitetura:** padrão Broker, variante **indireta em estrela**: todo tráfego externo entra pelo broker central.
- **Como funciona:** `dispatch` (`M/broker/Broker.java:95`) passa a invocação pela cadeia de interceptors e chama `route` (`:110`), que decide:
  1. o objeto é deste processo? Executa local (`local`, `:129`);
  2. senão, alguém registrou esse objeto no Lookup? Repassa pela conexão desse nó (`:114`);
  3. senão, existe conexão com o broker central (`upstream`)? Manda para ele;
  4. senão, erro `UNAVAILABLE`.
- `handle` (`:157`) é a porta de entrada do protocolo binário (TCP, UDP e gRPC). Trata REGISTER e HEARTBEAT, e transforma REQUEST/ONEWAY/SYNC em `dispatch`.
- **Proteção contra laço:** um nó não devolve ao broker central uma chamada que veio dele para um objeto que ele não tem. Responde `NOT_FOUND`.
- **Por quê indireto:** os nós na AWS ficam sem porta aberta; o cliente conhece um só endereço; mantém a arquitetura do trabalho 1. **Custo:** um salto a mais e o broker central como ponto único de falha.

### 8.2 Server Request Handler = Protocol Plug-Ins

- **Padrões:** Server Request Handler + Protocol Plug-In.
- **Como funciona:** todo plug-in implementa `ServerRequestHandler` (`M/transport/ServerRequestHandler.java`), com `start(Broker)` e `stop()`. A única tarefa do plug-in é **traduzir o formato da rede para uma `Invocation` neutra** (`M/protocol/Invocation.java:12`) e entregar ao Broker. Nenhum plug-in conhece objeto, método ou regra de negócio.

| Plug-in | Arquivo | Formato | Modelo de threads |
|---|---|---|---|
| HTTP | `M/transport/http/HttpPlugin.java` | JSON, `VERBO /objeto/operação` | servidor HTTP do JDK com **uma thread virtual por requisição**; a resposta sai num Result Callback |
| TCP | `M/transport/tcp/TcpPlugin.java` | binário com prefixo de tamanho | uma thread de plataforma aceita conexões; **uma thread virtual por conexão** lê as mensagens |
| UDP | `M/transport/udp/UdpPlugin.java` | binário, um datagrama por mensagem | **uma thread** lê todos os datagramas; responde ao endereço de origem |
| gRPC | `dpb-broker/.../server/GrpcPlugin.java` | binário dentro de um stream bidirecional | event loop do Netty (reactor) + threads virtuais |

- **Por quê:** é o padrão Protocol Plug-In (peso 3,0 em extensão). O gRPC fica **fora** do middleware de propósito, para provar que um protocolo novo entra sem alterar o middleware.
- **Concorrência:** é um **Half-Sync/Half-Async**. A thread de leitura nunca executa lógica: decodifica, chama `dispatch`, que devolve um `CompletableFuture`, e volta a ler. Quem executa é o executor do objeto (seção 8.9).

### 8.3 Client Request Handler = `Connection` + `SingleSocketChannel`

- **Padrões:** Client Request Handler (livro) + **Single-Socket Channel** e **Request Pipeline** (Joshi).
- **Como funciona:**
  - `SingleSocketChannel` (`M/channel/SingleSocketChannel.java`) faz o *framing* TCP: escreve `[tamanho][mensagem]` e lê de volta. Usa `ReentrantLock` para não prender a thread virtual ao carrier.
  - `Connection` (`M/transport/tcp/Connection.java`) põe **várias requisições em paralelo na mesma conexão**. Cada envio ganha um `requestId` e um `CompletableFuture` guardado num mapa (`request`, `:73`). A thread de leitura (`readLoop`, `:94`) casa cada resposta com seu future pelo `requestId`. Se nada chegar em 5 s, timeout.
  - A mesma `Connection` é **bidirecional**: o broker central manda pedidos ao nó e o nó manda pedidos a ele (ex.: authorizer chamando o ledger) pelo mesmo socket.
- **Por quê:** no trabalho 1 cada nó atendia uma requisição por vez (*stop-and-wait*). Com multiplexação, uma única conexão aguenta muitas requisições simultâneas.
- **Desvio do livro:** não há uma classe chamada `ClientRequestHandler`; a `Connection` faz esse papel.

### 8.4 Marshaller

- **Padrão:** Marshaller, com **dois formatos**.
- **Como funciona:**
  - `Marshaller` (`M/marshaller/Marshaller.java`): o **envelope** binário. `marshall`/`unmarshall` (`:35`, `:45`) tratam `[tipo][requestId][tamanho][payload]`; `encodeInvocation`/`decodeInvocation` (`:61`, `:78`) tratam `[objectId][operação][encoding][contexto][corpo]`. Também codifica erros e registros.
  - `BinaryCodec`: argumentos **pela ordem e pelo tipo** dos parâmetros do método (`int` 4 B, `long` 8 B, enum = ordinal, record = campos em ordem, `List` = tamanho + itens). Não leva nomes, por isso é compacto.
  - `JsonCodec` (Gson): argumentos **pelo nome do `@Param`**. Legível, ótimo para curl e para a apresentação.
- **Regra:** a resposta sai no mesmo formato da entrada. O broker central **não decodifica argumentos**: repassa o corpo e o campo `encoding`. Por isso ele não conhece nenhuma classe de negócio.
- **Por quê dois formatos:** a spec pede HTTP; o binário mantém o protocolo do trabalho 1 e os testes de carga.

### 8.5 Invocation Interceptor + Invocation Context

- **Padrões:** Invocation Interceptor, Invocation Context.
- **Como funciona:**
  - Interceptor = `intercept(inv, next)` (`M/interceptor/InvocationInterceptor.java`): faz algo antes, chama `next` e faz algo depois. O Broker monta a cadeia em `proceed` (`M/broker/Broker.java:99`).
  - `LoggingInterceptor` (`M/interceptor/LoggingInterceptor.java:16`) cria um `traceId` se a chamada não trouxer um e mede o tempo.
  - O contexto é o mapa `context` da `Invocation`: `traceId`, `client` (dono da instância por cliente) e `http.method`. Ele viaja no protocolo binário, então atravessa os nós.
  - `Requestor.propagate` (`M/client/Requestor.java:102`) copia o `traceId` da chamada em curso (`Invoker.current()`) para as chamadas que ela faz. Resultado: `payments/authorize`, `ledger/credit` e `statement/record` aparecem nos logs com o **mesmo** trace.

### 8.6 Invoker

- **Padrão:** Invoker, com **despacho por reflexão**.
- **Como funciona** (`M/invoker/Invoker.java`):
  1. `register` (`:48`) lê as anotações uma vez e valida: todo parâmetro tem `@Param`, sem rotas ou ids duplicados, objeto por cliente precisa ser `Serializable`.
  2. `invoke` (`:89`) acha o objeto pelo `objectId` e o método pelo `@MethodMapping.path`; confere o verbo HTTP; decodifica os argumentos (JSON por nome ou binário por posição); pede a instância ao `InstanceManager`; chama o método; codifica o retorno; devolve a instância (`release`).
  3. Exceção do método vira `RemotingException` do tipo `APPLICATION`.
- **Por quê:** a spec dá nota maior quanto mais a assinatura Java for preservada. O objeto remoto é uma classe comum:

```java
@RemoteObject(id = "fees", lifecycle = RemoteObject.Lifecycle.PER_REQUEST)
public class FeeController {
    @MethodMapping(method = MethodMapping.HttpMethod.GET, path = "quote")
    public FeeQuoteDTO quote(@Param(name = "cardNumber") String cardNumber,
                             @Param(name = "amount") long amount,
                             @Param(name = "installments") long installments) { ... }
}
broker.register(FeeController.class, () -> new FeeController(service));
```

Tipos aceitos em argumentos e retorno: `String`, `int`, `long`, `boolean`, enums, records e `List` desses.

### 8.7 Ciclo de vida (`InstanceManager`)

- **Padrões:** Static Instance, Lazy Acquisition, Per-Request Instance, Pooling, Client-Dependent Instance, Leasing, Passivation.
- **Como funciona:** `@RemoteObject(lifecycle = ...)` escolhe uma estratégia em `M/lifecycle/InstanceManager.java`. Todas têm `acquire` (antes da chamada) e `release` (depois).

| Objeto | Estratégia | Classe | Por quê |
|---|---|---|---|
| `ledger` | **Static + Lazy Acquisition**: uma instância, criada no primeiro uso | `Static` (`:44`) | o saldo é único; criar a cada chamada perderia o estado |
| `fees` | **Per-Request**: uma nova por chamada | `PerRequest` (`:71`) | não tem estado; criar é barato |
| `payments` | **Pooling**: até 32 instâncias reaproveitadas; pool esgotado espera 5 s e responde `UNAVAILABLE` | `Pooled` (`:85`) | atende pagamentos em paralelo com limite de recursos |
| `statement` | **Client-Dependent + Leasing + Passivation**: uma instância por `X-Client-Id`; após 15 s sem uso é gravada em disco e sai da memória; a próxima chamada a reativa | `ClientDependent` (`:133`) | extrato é por lojista; passivar libera memória de clientes inativos |

A reativação lê o arquivo com um filtro de desserialização (`:135`) que só aceita classes do projeto e de `java.util`/`java.lang`.

### 8.8 Identificação: Object Id, Absolute Object Reference, Lookup + Leasing

- **Padrões:** Object Id, Absolute Object Reference, Lookup, Leasing, e o Location Forwarder da infraestrutura estendida.
- **Como funciona:**
  - **Object Id** = `@RemoteObject(id = "payments")`.
  - **Absolute Object Reference** = `dpb://ip:porta/objectId` (`M/broker/ObjectReference.java`). A porta entra para diferenciar dois nós no mesmo IP.
  - **Lookup** (`M/broker/Lookup.java`): mapa `objectId -> lista de leases`. `register` (`:39`) é chamado quando um nó envia REGISTER; `resolve` (`:65`) faz **round robin** entre os leases vivos; `sweep` (`:75`) remove leases vencidos e fecha a conexão do nó.
  - **Leasing dos nós:** o nó registra com lease de 9 s e envia HEARTBEAT a cada 3 s (`Broker.connect`, `M/broker/Broker.java:204`). Se o nó travar, o lease vence e ele sai do Lookup. Se cair, reconecta a cada 2 s e se registra de novo.
  - `GET /_lookup` mostra as referências registradas.
- **Arquitetura:** registro com **auto-registro** e **descoberta do lado do servidor** (o broker central resolve, o cliente nem sabe onde está o objeto). Em termos do livro, o broker central funciona como **Location Forwarder**.

```mermaid
sequenceDiagram
    participant N as Nó (Authorizer ou Ledger)
    participant G as Broker central (Broker.handle)
    participant L as Lookup

    N->>G: conecta TCP :9090
    N->>G: REGISTER [lease 9000 ms, ids: payments, fees]
    G->>L: register(conexão, ids)
    G-->>N: REGISTER_ACK
    loop a cada 3 s
        N->>G: HEARTBEAT
        G->>L: renew(conexão)
        G-->>N: HEARTBEAT_ACK
    end
    Note over L: sweep a cada 1 s: lease vencido sai do Lookup e a conexão fecha
    Note over N: conexão caiu: espera 2 s, reconecta e registra de novo
```

### 8.9 Executores: onde a lógica roda

`Broker.register(classe, fábrica, executor)` deixa cada objeto escolher **em que thread** executa (`M/broker/Broker.java:74`):

| Objeto | Executor | Modelo (tabela 5.4) |
|---|---|---|
| `payments`, `fees`, `statement` | padrão do Broker: thread virtual por invocação | thread por requisição |
| `ledger` | `SingularUpdateQueue` (`dpb-ledger/.../queue/SingularUpdateQueue.java`): fila com 10 000 posições e **uma** thread | Singular Update Queue (Joshi) |

Com uma só thread aplicando créditos e estornos, o saldo nunca sofre condição de corrida e não precisa de lock. Fila cheia responde `UNAVAILABLE` (`execute`, `:40`) em vez de descartar em silêncio.

### 8.10 Requestor, Client Proxy e assincronia

- **Padrões:** Requestor, Client Proxy, Fire and Forget, Sync with Server, Poll Object, Result Callback.
- **Como funciona** (`M/client/Requestor.java`): o Requestor oferece os 5 modos. Todos chamam `broker.dispatch` com um `Mode` (`TWOWAY`, `ONEWAY`, `SYNC`); o que muda é como o resultado volta.

| Modo | Método | Mensagem binária | HTTP (`X-Invocation-Mode`) | Quem usa no projeto |
|---|---|---|---|---|
| Síncrono | `invoke(inv)` (`:31`) | REQUEST | ausente | Client Proxy do ledger |
| Result Callback | `invoke(inv, callback)` (`:36`) | REQUEST | ausente | `HttpPlugin`: responde ao navegador dentro do callback |
| Poll Object | `invokeAsync(inv)` (`:42`) -> `PollObject` | REQUEST | `poll`, resultado em `GET /_poll/{id}` | testes e curl |
| Fire and Forget | `fireAndForget(...)` (`:47`, `:61`) | ONEWAY (sem resposta) | `oneway` -> 202 | `PaymentService` grava o extrato no `statement` |
| Sync with Server | `syncWithServer(inv)` (`:56`) | SYNC (resposta vazia ao **aceitar**) | `sync` -> 202 | testes e curl |

- **Client Proxy** = `proxy(LedgerClient.class)` (`:74`), feito com `java.lang.reflect.Proxy`. O authorizer escreve `ledger.credit(mid, valor)` como se fosse local; o proxy transforma a chamada em `Invocation` binária e decodifica o `long` de retorno.
- **Interface Description** = a interface Java `LedgerClient` (`dpb-authorizer/.../client/LedgerClient.java`), anotada com o mesmo `@RemoteObject(id = "ledger")` do servidor.

### 8.11 Remoting Error

- **Padrão:** Remoting Error.
- **Como funciona:** `RemotingException` (`M/protocol/RemotingException.java`) tem um `Kind`, que vira mensagem `ERROR` no binário e status no HTTP:

| Kind | HTTP | Quando |
|---|---|---|
| `BAD_REQUEST` | 400 | mensagem malformada, verbo errado, argumento inválido |
| `NOT_FOUND` | 404 | objeto ou operação inexistente |
| `APPLICATION` | 422 | o método do negócio lançou exceção |
| `UNAVAILABLE` | 503 | nó fora do ar, timeout, pool esgotado, fila cheia |

- **Por quê:** separa erro de negócio de erro de infraestrutura. O `PaymentService` usa isso: `APPLICATION` vira REJECTED; qualquer outro vira FAILED (`dpb-authorizer/.../service/PaymentService.java:72`).

## 9. Fluxo completo: um pagamento por HTTP

`curl -X POST localhost:8080/payments/authorize -d '{...}'`. Os números seguem a ordem das chamadas.

```mermaid
sequenceDiagram
    autonumber
    participant C as curl
    box Broker central
        participant GH as HttpPlugin (SRH)
        participant GB as Broker + Interceptor
        participant GL as Lookup
        participant GC as Connection
    end
    box Authorizer
        participant AC as Connection (SRH)
        participant AB as Broker
        participant AI as Invoker + Pool
        participant PC as PaymentController
        participant PX as Client Proxy LedgerClient
    end
    box Ledger
        participant LC as Connection (SRH)
        participant LQ as Singular Update Queue
        participant LI as Invoker
        participant LG as LedgerController
    end

    C->>GH: POST /payments/authorize (JSON)
    GH->>GB: Invocation(payments, authorize, JSON) via Requestor com callback
    GB->>GB: LoggingInterceptor cria traceId
    GB->>GL: resolve("payments")
    GL-->>GB: conexão do authorizer (round robin)
    GB->>GC: call(inv): Marshaller.encodeInvocation, REQUEST id=7
    GC->>AC: bytes TCP
    AC->>AB: Marshaller.unmarshall + decodeInvocation, handle
    AB->>AI: route: objeto local, executa numa thread virtual
    AI->>AI: pool.acquire, JsonCodec.decodeArgs
    AI->>PC: authorize(mid, operation, cardNumber, ...)
    PC->>PX: ledger.credit(mid, 9800)
    PX->>AB: Invocation(ledger, credit, BINARY, traceId), dispatch
    AB->>AC: route: não é local, vai pelo upstream
    AC->>GC: REQUEST id=12 (mesma conexão)
    GC->>GB: handle, dispatch
    GB->>GL: resolve("ledger")
    GB->>LC: REQUEST (conexão do ledger)
    LC->>LQ: handle, dispatch, route local, execute
    LQ->>LI: invoke (uma thread, em ordem)
    LI->>LG: credit(mid, 9800)
    LG-->>LI: novo saldo (long)
    LI-->>LC: BinaryCodec.encode, RESPONSE
    LC-->>GC: RESPONSE
    GC-->>AC: RESPONSE id=12
    AC-->>PX: future completo, BinaryCodec.decode
    PX-->>PC: long
    PC->>AB: fireAndForget(statement, record), ONEWAY, sem esperar
    PC-->>AI: PaymentResponseDTO
    AI-->>AC: pool.release, JsonCodec.encode, RESPONSE id=7
    AC-->>GC: RESPONSE id=7
    GC-->>GH: future completo, callback
    GH-->>C: 200 JSON
```

Pelo protocolo binário (`pay.py`, TCP/UDP/gRPC) o fluxo é igual. Mudam só o primeiro e o último passo: entra pelo `TcpPlugin`/`UdpPlugin`/`GrpcPlugin` em vez do `HttpPlugin`, e o corpo vem em `BINARY`.

## 10. Tabela-resumo: arquitetura por componente

| Componente | Arquitetura / padrão escolhido | Alternativas que existiam | Arquivos |
|---|---|---|---|
| Topologia | Broker **indireto** em estrela (Broker central + Location Forwarder) | broker direto (RMI), peer-to-peer | `M/broker/Broker.java`, `dpb-broker/.../Main.java` |
| Estilo de comunicação | **objetos distribuídos** (RMI-like) com entrada **REST** (HTTP/JSON) e **RPC binário** | MOM, pub/sub | todo o `M/` |
| Server Request Handler | **Protocol Plug-Ins** que só traduzem para `Invocation` | um servidor escrito à mão por protocolo (trabalho 1) | `M/transport/**`, `GrpcPlugin.java` |
| Concorrência na entrada | **Half-Sync/Half-Async**: leitura não bloqueia, execução em outro executor | iterativo, pool fixo | `Connection.readLoop`, `Broker.local` |
| Client Request Handler | conexão TCP única **multiplexada** por `requestId` | uma conexão por chamada, stop-and-wait | `M/transport/tcp/Connection.java`, `M/channel/SingleSocketChannel.java` |
| Marshaller | **binário posicional** + **JSON por nome** | Java Serialization, Protobuf | `M/marshaller/*` |
| Invoker | despacho por **reflexão** sobre `@RemoteObject`/`@MethodMapping`/`@Param` | despachar por tipo de mensagem (trabalho 1) | `M/invoker/Invoker.java` |
| Ciclo de vida | Static+Lazy, Per-Request, Pooling, Client-Dependent+Leasing+Passivation | instância única para tudo | `M/lifecycle/InstanceManager.java` |
| Identificação | Object Id + AOR `dpb://ip:porta/id` + **Lookup com auto-registro e lease** | configuração fixa, serviço de nomes separado | `M/broker/Lookup.java`, `M/broker/ObjectReference.java` |
| Descoberta | **lado do servidor** (broker central resolve = Location Forwarder), round robin | lado do cliente | `Lookup.resolve` |
| Detecção de falha | **Leasing** com HEARTBEAT e ACK | heartbeat sem resposta (trabalho 1) | `Broker.connect`, `Lookup.sweep` |
| Extensão | **Interceptor** em cadeia + **Invocation Context** propagado | AOP, parâmetros extras no método | `M/interceptor/*`, `Requestor.propagate` |
| Cliente | **Requestor** + **Client Proxy** (`java.lang.reflect.Proxy`) | montar bytes à mão | `M/client/Requestor.java` |
| Assincronia | Fire and Forget, Sync with Server, Poll Object, Result Callback | só síncrono | `M/client/*`, `HttpPlugin` |
| Estado do ledger | **Singular Update Queue** (uma thread) | locks, banco de dados | `dpb-ledger/.../queue/SingularUpdateQueue.java` |
| Erros | **Remoting Error** tipado (4 kinds) | texto solto | `M/protocol/RemotingException.java` |

## 11. Referência rápida

### HTTP (porta 8080)

`VERBO /{objectId}/{operação}`, argumentos no corpo JSON e/ou na query string.

| Cabeçalho | Efeito |
|---|---|
| `X-Client-Id` | contexto `client` (obrigatório em objetos CLIENT_DEPENDENT) |
| `X-Trace-Id` | contexto `traceId` (propagado entre nós) |
| `X-Invocation-Mode` | ausente: síncrono; `oneway`: Fire and Forget (202); `sync`: Sync with Server (202 após aceite); `poll`: Poll Object (202 + `{"poll":"/_poll/<id>"}`) |

`GET /_lookup` lista as referências. Erros: `{"error":..., "kind":...}` com 400, 404, 422 ou 503.

```bash
curl -X POST localhost:8080/payments/authorize -d '{"mid":"100202604812345","operation":"PAYMENT","cardNumber":"4111111111111111","expMonth":12,"expYear":2028,"amount":10000,"installments":1}'
curl "localhost:8080/fees/quote?cardNumber=4111111111111111&amount=10000&installments=3"
curl "localhost:8080/ledger/balance?mid=100202604812345"
curl -H "X-Client-Id: 100202604812345" localhost:8080/statement/entries
curl -X POST localhost:8080/ledger/credit -H "X-Invocation-Mode: poll" -d '{"mid":"100202604812345","amount":5}'
curl localhost:8080/_lookup
```

### Protocolo binário (TCP, UDP, gRPC)

Mensagem: `[type u8][requestId i32][payloadLength i32][payload]`. No TCP, precedida de um `i32` com o tamanho.

| Tipo | Código | Payload |
|---|---|---|
| REQUEST / ONEWAY / SYNC | 1 / 7 / 8 | `[objectId str8][operation str8][encoding u8][ctxCount u8]{chave str8, valor str8}[corpo]` |
| RESPONSE | 2 | corpo do retorno (vazio em `void` e no aceite de SYNC) |
| HEARTBEAT / HEARTBEAT_ACK | 3 / 4 | vazio; renova o lease do nó |
| REGISTER / REGISTER_ACK | 5 / 6 | `[leaseMs i32][count u8]{objectId str8}` / vazio |
| ERROR | 99 | `[kind u8][mensagem UTF-8]`; kind: 0 BAD_REQUEST, 1 NOT_FOUND, 2 APPLICATION, 3 UNAVAILABLE |

`str8` = `[u8 tamanho][UTF-8]`. O exemplo byte a byte está em [server_request_hex.md](server_request_hex.md).

## 12. Desvios do livro e limitações

Desvios conscientes, bons de saber para a arguição:

- Não existe classe `ClientRequestHandler`: a `Connection` faz esse papel e também serve de Server Request Handler para quem está do outro lado do socket.
- O Requestor não fala direto com a rede: passa pelo `Broker.dispatch`, que decide entre local e remoto.
- Passivation só existe no ciclo de vida por cliente, onde faz sentido.
- Interface Description é a própria interface Java anotada; não há IDL separada.

Limitações conhecidas:

- A idempotência é local a cada authorizer (repositório em memória).
- Com mais de um ledger, o round robin dividiria os saldos; por isso só um é implantado.
- Resultados de poll nunca consultados ficam na memória do broker central.
- Não há autenticação entre nós: qualquer processo que alcance a porta 9090 pode registrar objetos.
