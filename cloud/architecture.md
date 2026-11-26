# Especificação da Arquitetura em Nuvem (AWS) - Distributed Payment Broker

Este documento descreve a topologia de rede, controle de portas via Network ACL (NACL), computação e os padrões distribuídos implementados no ambiente de nuvem na AWS para a execução de testes de carga e capacidade com o JMeter.

---

## 1. Topologia de Rede e Padrão de Auto-Registro (Self-Registration)

A infraestrutura é provisionada em uma **VPC dedicada** com roteamento interno e padrão **Self-Registration (Auto-Registro)**:
* O **`dpb-broker`** é a âncora fixa do cluster: possui **Elastic IP público fixo** e **IP privado estático `10.0.1.10`**.
* O **`dpb-ledger`** e as instâncias do **`dpb-authorizer`** recebem IPs privados dinâmicos via DHCP da VPC, sobem os próprios plug-ins (authorizer em `8081`/`9081`, ledger em `8082`/`9082`) e se registram no Lookup do broker em `10.0.1.10:9090`, informando objetos e portas.
* **Direct Broker:** quem chama pergunta ao Lookup (`10.0.1.10:8080/_lookup/{objeto}`) e conecta direto no nó. O broker não repassa chamadas.

```text
                    INTERNET (só SSH; JMeter e clientes entram pelo API Gateway :8000)
                                                │
                          ┌─────────────────────┼─────────────────────┐
                          │                     │                     │
                     SSH (Porta 22)        SSH (Porta 22)        SSH (Porta 22)
                          │                     │                     │
                          ▼                     ▼                     ▼
┌─────────────────────────────────────────────────────────────────────────────────────┐
│ VPC: 10.0.0.0/16  |  Subnet Pública: 10.0.1.0/24 (us-east-1a)                      │
│ Internet Gateway: dpb-igw                                                          │
│                                                                                     │
│ CONTROLE DE ACESSO: VPC Network ACL (NACL - 100% Gratuito, a nível de Subnet)       │
│  - Regra 100: SSH (22)                                                              │
│  - Regra 150: Tráfego Interno VPC (10.0.0.0/16)                                     │
│  - Regras 160/170: Portas Efêmeras de Retorno (1024-65535)                          │
│                                                                                     │
│  ┌───────────────────────────────────────────────────────────────────────────────┐  │
│  │ [EC2: dpb-broker] (t3.micro - Amazon Linux 2023)                             │  │
│  │ - IP Público Fixo: AWS Elastic IP (EIP)                                      │  │
│  │ - IP Privado Fixo: 10.0.1.10 (Âncora do Cluster)                              │  │
│  │ - Porta pública: 22 (SSH). 8080 e 9090 só de dentro da VPC                    │  │
│  └──────────────────────────────────────┬────────────────────────────────────────┘  │
│                                         │                                           │
│                                         │ Rede Interna (VPC 10.0.1.0/24)            │
│                                         │ (registro e heartbeat no TCP 9090)        │
│                       ┌─────────────────┼─────────────────┐                         │
│                       ▼                 ▼                 ▼                         │
│  ┌───────────────────────────┐ ┌────────────────┐ ┌───────────────────────────────┐ │
│  │ [EC2: dpb-authorizer-1]   │ │[authorizer-N]  │ │ [EC2: dpb-ledger]             │ │
│  │ - Stateless (Instância 1) │ │- Stateless (N) │ │ - Stateful                    │ │
│  │ - IP Privado: Dinâmico    │ │- IP: Dinâmico  │ │ - IP Privado: Dinâmico        │ │
│  │ - Self-Registration TCP   │ │- Self-Registr. │ │ - Self-Registration TCP       │ │
│  │ - 8081/9081 só da VPC     │ │- 8081/9081 VPC │ │ - 8082/9082 só da VPC         │ │
│  └───────────────────────────┘ └────────────────┘ └───────────────────────────────┘ │
└─────────────────────────────────────────────────────────────────────────────────────┘
```

---

## 2. Matriz de Instâncias e Especificações de Hardware

Todas as instâncias utilizam **`t3.micro`** com virtualização HVM e sistema operacional **Amazon Linux 2023**:

| Componente | Papel | Estado | Tipo EC2 | IP Privado | IP Público | Portas de Entrada |
| :--- | :--- | :---: | :---: | :---: | :---: | :--- |
| **`dpb-broker`** | Lookup do Direct Broker (plug-ins HTTP e TCP, não repassa chamadas) | Stateless | `t3.micro` | `10.0.1.10` (Fixo) | **Elastic IP** (Fixo) | `22` (SSH) + `8080` e `9090` só da VPC (`10.0.0.0/16`) |
| **`dpb-ledger`** | Banco & Livro-Razão Contábil | **Stateful** | `t3.micro` | Dinâmico (DHCP) | Dinâmico (SSH) | `22` (SSH) + VPC Interna (`10.0.0.0/16`) |
| **`dpb-authorizer`** | Autorizador de Cartões (count = N) | **Stateless** | `t3.micro` | Dinâmico (DHCP) | Dinâmico (SSH) | `22` (SSH) + VPC Interna (`10.0.0.0/16`) |

* **Escalabilidade:** A quantidade de instâncias do `authorizer` é controlada pela variável `authorizer_count` no Terraform (padrão: 2).
* **Runtime:** Amazon Corretto Java 21 Headless (instalado automaticamente via Cloud-Init).
* **Armazenamento:** 8 GB EBS gp3 (SSD).

---

## 3. Padrões Distribuídos Aplicados na Nuvem

1. **Single-Socket Channel (*Patterns of Distributed Systems*):**
   * Cada nó mantém uma única conexão TCP com o Lookup (`10.0.1.10:9090`) para registro e heartbeat.
   * Quem chama um nó abre uma conexão TCP direta com ele e a reaproveita para todas as chamadas, multiplexadas por `requestId`.

2. **Self-Registration & Service Discovery:**
   * Ledger e Authorizers enviam `REGISTER` ao subir, com os Object Ids que hospedam, as portas HTTP e TCP e a duração do lease. O broker os guarda no `Lookup` do middleware (ver `middleware.md`).

3. **Heartbeat & Resiliência (Leasing):**
   * Cada nó envia `HEARTBEAT` a cada 3 segundos, renovando seu lease de 9 segundos. Lease vencido ou conexão caída removem o nó do `Lookup`.

4. **Load Balancing Round-Robin (Client-Side Discovery):**
   * O Lookup devolve todas as instâncias vivas do Authorizer, e o cliente (orchestrator, MCP server ou outro nó) alterna entre elas.

---

## 4. Segurança e Liberação de Portas via VPC Network ACL (100% Gratuito)

Para respeitar os limites da conta gratuita da AWS e **evitar qualquer custo de serviços gerenciados pagos (como AWS Network Firewall)**, todo o controle de portas e filtragem de pacotes é implementado na **VPC Network ACL (`aws_network_acl`)** a nível de subnet:

### Regras de Entrada (Ingress):
* **Regra 100 (`TCP 22`):** Permite acesso SSH administrativo.
* **Regra 150 (`ALL 10.0.0.0/16`):** Permite comunicação irrestrita entre os nós internos dentro da VPC.
* **Regras 160 e 170 (`TCP/UDP 1024-65535`):** Permite tráfego de retorno em portas efêmeras.

### Única porta de entrada: o API Gateway
Nenhum processo do legado aceita conexão de fora da VPC. O broker (`dpb-broker-sg`) libera `8080` e `9090` só para `10.0.0.0/16`, e os nós (`dpb-internal-sg`) só aceitam tráfego da VPC: o orchestrator e o MCP server consultam o Lookup no `8080` e chamam os nós direto, e os nós se registram no `9090`. Clientes e JMeter entram pelo API Gateway (`:8000`), que repassa ao orchestrator.

### Regras de Saída (Egress):
* **Regra 100 (`ALL 0.0.0.0/0`):** Saída livre para internet para downloads de pacotes do sistema operacional (`dnf install`) e respostas a clientes.

---

## 5. Guia de Execução e Deploy

### Passo 1: Executar o Deploy Automatizado
A partir da raiz do repositório:
```bash
./cloud/deploy.sh
```

### Passo 2: Testar pelo API Gateway
Após o deploy, o script exibe o endereço do API Gateway, a única entrada pública:
```bash
curl -X POST http://<IP_GATEWAY>:8000/payments -H 'Content-Type: application/json' -d '{"mid":"100202607965432","operation":"PAYMENT","cardNumber":"4111111111111111","expMonth":12,"expYear":2030,"amount":10000,"installments":1}'
./scripts/demo/07-jmeter.sh
```

### Passo 3: Escalar o Authorizer (Ex: subir 4 instâncias)
```bash
cd cloud
terraform apply -var="authorizer_count=4" -auto-approve
```

### Passo 4: Destruir a Infraestrutura (Teardown)
```bash
cd cloud
terraform destroy -auto-approve
```
