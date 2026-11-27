terraform {
  required_version = ">= 1.0.0"
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.0"
    }
    tls = {
      source  = "hashicorp/tls"
      version = "~> 4.0"
    }
    local = {
      source  = "hashicorp/local"
      version = "~> 2.4"
    }
  }
}

variable "aws_region" {
  type        = string
  default     = "us-east-1"
  description = "Região AWS de provisionamento"
}

variable "authorizer_count" {
  type        = number
  default     = 2
  description = "Quantidade de instâncias stateless do Authorizer (escalável: 2, 3, 4, etc.)"
}

variable "admin_cidr" {
  type        = string
  description = "Seu IP em CIDR (ex.: 1.2.3.4/32): unico que acessa SSH e paineis das maquinas novas"
}

provider "aws" {
  region = var.aws_region
}

# ============================================================
# 1. REDE: VPC, Subnet e Internet Gateway
# ============================================================
resource "aws_vpc" "dpb_vpc" {
  cidr_block           = "10.0.0.0/16"
  enable_dns_hostnames = true
  enable_dns_support   = true

  tags = {
    Name = "dpb-vpc"
  }
}

resource "aws_internet_gateway" "dpb_igw" {
  vpc_id = aws_vpc.dpb_vpc.id

  tags = {
    Name = "dpb-igw"
  }
}

resource "aws_subnet" "dpb_subnet" {
  vpc_id                  = aws_vpc.dpb_vpc.id
  cidr_block              = "10.0.1.0/24"
  map_public_ip_on_launch = true
  availability_zone       = "${var.aws_region}a"

  tags = {
    Name = "dpb-subnet-public"
  }
}

resource "aws_route_table" "dpb_rt" {
  vpc_id = aws_vpc.dpb_vpc.id

  route {
    cidr_block = "0.0.0.0/0"
    gateway_id = aws_internet_gateway.dpb_igw.id
  }

  tags = {
    Name = "dpb-route-table"
  }
}

resource "aws_route_table_association" "dpb_rta" {
  subnet_id      = aws_subnet.dpb_subnet.id
  route_table_id = aws_route_table.dpb_rt.id
}

# ============================================================
# 2. CONTROLE DE ACESSO: VPC Network ACL (NACL - 100% Gratuito)
# ============================================================
resource "aws_network_acl" "dpb_nacl" {
  vpc_id     = aws_vpc.dpb_vpc.id
  subnet_ids = [aws_subnet.dpb_subnet.id]

  ingress {
    rule_no    = 100
    protocol   = "tcp"
    action     = "allow"
    cidr_block = "0.0.0.0/0"
    from_port  = 22
    to_port    = 22
  }

  ingress {
    rule_no    = 110
    protocol   = "tcp"
    action     = "allow"
    cidr_block = "0.0.0.0/0"
    from_port  = 8080
    to_port    = 8080
  }

  ingress {
    rule_no    = 120
    protocol   = "tcp"
    action     = "allow"
    cidr_block = "0.0.0.0/0"
    from_port  = 9090
    to_port    = 9090
  }

  ingress {
    rule_no    = 130
    protocol   = "udp"
    action     = "allow"
    cidr_block = "0.0.0.0/0"
    from_port  = 9090
    to_port    = 9090
  }

  ingress {
    rule_no    = 140
    protocol   = "tcp"
    action     = "allow"
    cidr_block = "0.0.0.0/0"
    from_port  = 50051
    to_port    = 50051
  }

  ingress {
    rule_no    = 150
    protocol   = "-1"
    action     = "allow"
    cidr_block = "10.0.0.0/16"
    from_port  = 0
    to_port    = 0
  }

  ingress {
    rule_no    = 160
    protocol   = "tcp"
    action     = "allow"
    cidr_block = "0.0.0.0/0"
    from_port  = 1024
    to_port    = 65535
  }

  ingress {
    rule_no    = 170
    protocol   = "udp"
    action     = "allow"
    cidr_block = "0.0.0.0/0"
    from_port  = 1024
    to_port    = 65535
  }

  egress {
    rule_no    = 100
    protocol   = "-1"
    action     = "allow"
    cidr_block = "0.0.0.0/0"
    from_port  = 0
    to_port    = 0
  }

  tags = {
    Name = "dpb-nacl"
  }
}

# ============================================================
# 3. SECURITY GROUPS (Camada nativa gratuita da AWS)
# ============================================================
resource "aws_security_group" "broker_sg" {
  name        = "dpb-broker-sg"
  description = "Security Group publico para o DPB Broker"
  vpc_id      = aws_vpc.dpb_vpc.id

  ingress {
    description = "SSH"
    from_port   = 22
    to_port     = 22
    protocol    = "tcp"
    cidr_blocks = [var.admin_cidr]
  }

  ingress {
    description = "JMeter UDP Sampler"
    from_port   = 9090
    to_port     = 9090
    protocol    = "udp"
    cidr_blocks = ["0.0.0.0/0"]
  }

  ingress {
    description = "JMeter TCP Sampler e Canais Internos TCP"
    from_port   = 9090
    to_port     = 9090
    protocol    = "tcp"
    cidr_blocks = ["0.0.0.0/0"]
  }

  ingress {
    description = "JMeter HTTP POST REST"
    from_port   = 8080
    to_port     = 8080
    protocol    = "tcp"
    cidr_blocks = ["0.0.0.0/0"]
  }

  ingress {
    description = "JMeter gRPC Stream"
    from_port   = 50051
    to_port     = 50051
    protocol    = "tcp"
    cidr_blocks = ["0.0.0.0/0"]
  }

  egress {
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = {
    Name = "dpb-broker-sg"
  }

  lifecycle {
    create_before_destroy = true
  }
}

resource "aws_security_group" "internal_sg" {
  name        = "dpb-internal-sg"
  description = "Security Group para Authorizer e Ledger (sem portas de aplicacao abertas para a internet)"
  vpc_id      = aws_vpc.dpb_vpc.id

  ingress {
    description = "SSH"
    from_port   = 22
    to_port     = 22
    protocol    = "tcp"
    cidr_blocks = [var.admin_cidr]
  }

  ingress {
    description = "Comunicacao interna VPC"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["10.0.0.0/16"]
  }

  egress {
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = {
    Name = "dpb-internal-sg"
  }
}

resource "aws_security_group" "gateway_sg" {
  name        = "dpb-api-gateway-sg"
  description = "API Gateway: unica porta publica da unidade 3"
  vpc_id      = aws_vpc.dpb_vpc.id

  ingress {
    description = "API Gateway (JMeter)"
    from_port   = 8000
    to_port     = 8000
    protocol    = "tcp"
    cidr_blocks = ["0.0.0.0/0"]
  }

  ingress {
    description = "SSH"
    from_port   = 22
    to_port     = 22
    protocol    = "tcp"
    cidr_blocks = [var.admin_cidr]
  }

  ingress {
    description = "Comunicacao interna VPC"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["10.0.0.0/16"]
  }

  egress {
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = {
    Name = "dpb-api-gateway-sg"
  }
}

resource "aws_security_group" "infra_sg" {
  name        = "dpb-plataforma-sg"
  description = "Eureka, Config, Vault e observabilidade"
  vpc_id      = aws_vpc.dpb_vpc.id

  lifecycle {
    create_before_destroy = true
  }

  ingress {
    description = "SSH e paineis (Eureka 8761-8762, Grafana 3000, Zipkin 9411)"
    from_port   = 0
    to_port     = 65535
    protocol    = "tcp"
    cidr_blocks = [var.admin_cidr]
  }

  ingress {
    description = "Comunicacao interna VPC"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["10.0.0.0/16"]
  }

  egress {
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = {
    Name = "dpb-plataforma-sg"
  }
}

resource "aws_security_group" "apps_sg" {
  name        = "dpb-apps-sg"
  description = "Orchestrator, dpb-ai e MCP server"
  vpc_id      = aws_vpc.dpb_vpc.id

  ingress {
    description = "SSH"
    from_port   = 22
    to_port     = 22
    protocol    = "tcp"
    cidr_blocks = [var.admin_cidr]
  }

  ingress {
    description = "Comunicacao interna VPC"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["10.0.0.0/16"]
  }

  egress {
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = {
    Name = "dpb-apps-sg"
  }
}

resource "aws_iam_role" "apps_role" {
  name = "dpb-apps-role"
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "ec2.amazonaws.com" }
      Action    = "sts:AssumeRole"
    }]
  })
}

resource "aws_iam_role_policy" "apps_bedrock" {
  name = "dpb-bedrock-invoke"
  role = aws_iam_role.apps_role.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect   = "Allow"
      Action   = ["bedrock:InvokeModel", "bedrock:InvokeModelWithResponseStream"]
      Resource = "*"
    }]
  })
}

resource "aws_iam_instance_profile" "apps_profile" {
  name = "dpb-apps-profile"
  role = aws_iam_role.apps_role.name
}

# ============================================================
# 4. CHAVE SSH AUTOMATICA
# ============================================================
resource "tls_private_key" "dpb_key" {
  algorithm = "RSA"
  rsa_bits  = 4096
}

resource "aws_key_pair" "dpb_key_pair" {
  key_name   = "dpb-cluster-key"
  public_key = tls_private_key.dpb_key.public_key_openssh
}

resource "local_file" "private_key" {
  content         = tls_private_key.dpb_key.private_key_pem
  filename        = "${path.module}/dpb-key.pem"
  file_permission = "0400"
}

# ============================================================
# 5. AMI E USER DATA (Amazon Linux 2023 + Java 21)
# ============================================================
data "aws_ami" "al2023" {
  most_recent = true
  owners      = ["amazon"]

  filter {
    name   = "name"
    values = ["al2023-ami-2023.*-x86_64"]
  }

  filter {
    name   = "virtualization-type"
    values = ["hvm"]
  }
}

locals {
  user_data_script = <<-EOF
    #!/bin/bash
    dnf update -y
    dnf install -y java-21-amazon-corretto-headless
    mkdir -p /opt/dpb
    chown -R ec2-user:ec2-user /opt/dpb
  EOF

  spring_hosts = "echo '${local.infra_ip} server1 server2' >> /etc/hosts"
  docker_setup = "dnf install -y docker && systemctl enable --now docker && usermod -aG docker ec2-user"
  infra_ip     = "10.0.1.20"
  apps_ip      = "10.0.1.30"
  gateway_ip   = "10.0.1.40"
  postgres_ip  = "10.0.1.50"
}

# ============================================================
# 6. INSTANCIAS EC2 (t3.micro)
# ============================================================
resource "aws_instance" "broker" {
  ami                    = data.aws_ami.al2023.id
  instance_type          = "t3.micro"
  subnet_id              = aws_subnet.dpb_subnet.id
  private_ip             = "10.0.1.10"
  vpc_security_group_ids = [aws_security_group.broker_sg.id]
  key_name               = aws_key_pair.dpb_key_pair.key_name
  metadata_options {
    http_tokens = "required"
  }
  user_data = local.user_data_script

  tags = {
    Name = "dpb-broker"
    Role = "broker"
  }
}

resource "aws_eip" "broker_eip" {
  instance = aws_instance.broker.id
  domain   = "vpc"

  tags = {
    Name = "dpb-broker-eip"
  }
}




resource "aws_instance" "ledger" {
  ami                    = data.aws_ami.al2023.id
  instance_type          = "t3.micro"
  subnet_id              = aws_subnet.dpb_subnet.id
  vpc_security_group_ids = [aws_security_group.internal_sg.id]
  key_name               = aws_key_pair.dpb_key_pair.key_name
  metadata_options {
    http_tokens = "required"
  }
  user_data = local.user_data_script

  tags = {
    Name = "dpb-ledger"
    Role = "ledger"
  }
}

resource "aws_instance" "authorizer" {
  count                  = var.authorizer_count
  ami                    = data.aws_ami.al2023.id
  instance_type          = "t3.micro"
  subnet_id              = aws_subnet.dpb_subnet.id
  vpc_security_group_ids = [aws_security_group.internal_sg.id]
  key_name               = aws_key_pair.dpb_key_pair.key_name
  metadata_options {
    http_tokens = "required"
  }
  user_data = local.user_data_script

  tags = {
    Name = "dpb-authorizer-${count.index + 1}"
    Role = "authorizer"
  }
}

resource "aws_instance" "infra" {
  ami                    = data.aws_ami.al2023.id
  instance_type          = "m7i-flex.large"
  subnet_id              = aws_subnet.dpb_subnet.id
  private_ip             = local.infra_ip
  vpc_security_group_ids = [aws_security_group.infra_sg.id]
  key_name               = aws_key_pair.dpb_key_pair.key_name
  metadata_options {
    http_tokens = "required"
  }
  user_data = join("\n", [
    local.user_data_script,
    local.spring_hosts,
    "dnf install -y docker",
    "systemctl enable --now docker",
    "usermod -aG docker ec2-user",
  ])

  root_block_device {
    volume_size = 20
  }

  tags = {
    Name = "dpb-infra"
    Role = "infra"
  }
}

resource "aws_instance" "gateway" {
  ami                    = data.aws_ami.al2023.id
  instance_type          = "t3.small"
  subnet_id              = aws_subnet.dpb_subnet.id
  private_ip             = local.gateway_ip
  vpc_security_group_ids = [aws_security_group.gateway_sg.id]
  key_name               = aws_key_pair.dpb_key_pair.key_name
  metadata_options {
    http_tokens = "required"
  }
  user_data = join("\n", [local.user_data_script, local.spring_hosts, local.docker_setup])

  tags = {
    Name = "dpb-api-gateway"
    Role = "gateway"
  }
}

resource "aws_instance" "postgres" {
  ami                    = data.aws_ami.al2023.id
  instance_type          = "t3.small"
  subnet_id              = aws_subnet.dpb_subnet.id
  private_ip             = local.postgres_ip
  vpc_security_group_ids = [aws_security_group.internal_sg.id]
  key_name               = aws_key_pair.dpb_key_pair.key_name
  metadata_options {
    http_tokens = "required"
  }
  user_data = join("\n", [local.user_data_script, local.docker_setup])

  root_block_device {
    volume_size = 20
  }

  tags = {
    Name = "dpb-postgres"
    Role = "postgres"
  }
}

resource "aws_instance" "apps" {
  ami                    = data.aws_ami.al2023.id
  instance_type          = "m7i-flex.large"
  subnet_id              = aws_subnet.dpb_subnet.id
  private_ip             = local.apps_ip
  vpc_security_group_ids = [aws_security_group.apps_sg.id]
  key_name               = aws_key_pair.dpb_key_pair.key_name
  metadata_options {
    http_tokens = "required"
  }
  iam_instance_profile = aws_iam_instance_profile.apps_profile.name
  user_data = join("\n", [
    local.user_data_script,
    local.spring_hosts,
    "sudo -u ec2-user bash -c 'curl -LsSf https://astral.sh/uv/install.sh | sh'",
  ])

  tags = {
    Name = "dpb-apps"
    Role = "apps"
  }
}

# ============================================================
# 6b. LAMBDA: validacao de cartao (Spring Cloud Function)
# ============================================================
resource "aws_iam_role" "validation_role" {
  name = "dpb-validation-role"
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "lambda.amazonaws.com" }
      Action    = "sts:AssumeRole"
    }]
  })
}

resource "aws_iam_role_policy_attachment" "validation_logs" {
  role       = aws_iam_role.validation_role.name
  policy_arn = "arn:aws:iam::aws:policy/service-role/AWSLambdaBasicExecutionRole"
}

locals {
  validation_jar = "${path.module}/../dpb-validation-function/target/dpb-validation-function-1.0.0-aws.jar"
}

resource "aws_lambda_function" "validation" {
  function_name    = "dpb-validation"
  role             = aws_iam_role.validation_role.arn
  runtime          = "java21"
  handler          = "org.springframework.cloud.function.adapter.aws.FunctionInvoker::handleRequest"
  filename         = local.validation_jar
  source_code_hash = filebase64sha256(local.validation_jar)
  memory_size      = 1024
  timeout          = 30

  environment {
    variables = {
      spring_cloud_function_definition = "validate"
    }
  }
}

resource "aws_lambda_function_url" "validation" {
  function_name      = aws_lambda_function.validation.function_name
  authorization_type = "NONE"
}

resource "aws_lambda_permission" "validation_url" {
  statement_id           = "FunctionUrlPublic"
  action                 = "lambda:InvokeFunctionUrl"
  function_name          = aws_lambda_function.validation.function_name
  principal              = "*"
  function_url_auth_type = "NONE"
}

resource "aws_lambda_permission" "validation_invoke" {
  statement_id  = "FunctionUrlInvoke"
  action        = "lambda:InvokeFunction"
  function_name = aws_lambda_function.validation.function_name
  principal     = "*"
}

# ============================================================
# 7. OUTPUTS
# ============================================================
output "broker_public_ip" {
  description = "IP Publico Fixo (Elastic IP) do Broker legado"
  value       = aws_eip.broker_eip.public_ip
}

output "broker_private_ip" {
  value = aws_instance.broker.private_ip
}

output "ledger_public_ip" {
  value = aws_instance.ledger.public_ip
}

output "ledger_private_ip" {
  value = aws_instance.ledger.private_ip
}

output "authorizer_public_ips" {
  description = "Lista de IPs publicos das instancias do Authorizer"
  value       = aws_instance.authorizer[*].public_ip
}

output "authorizer_private_ips" {
  description = "Lista de IPs privados das instancias do Authorizer"
  value       = aws_instance.authorizer[*].private_ip
}

output "infra_public_ip" {
  value = aws_instance.infra.public_ip
}

output "gateway_public_ip" {
  description = "API Gateway (Spring Cloud Gateway)"
  value       = aws_instance.gateway.public_ip
}

output "postgres_public_ip" {
  value = aws_instance.postgres.public_ip
}

output "apps_public_ip" {
  value = aws_instance.apps.public_ip
}

output "validation_url" {
  description = "Function URL da Lambda de validacao (DPB_VALIDATIONURL do orchestrator)"
  value       = "${aws_lambda_function_url.validation.function_url}validate"
}

output "ssh_commands" {
  description = "Comandos diretos para acesso SSH a cada instancia"
  value = merge(
    {
      broker      = "ssh -i dpb-key.pem ec2-user@${aws_eip.broker_eip.public_ip}"
      ledger      = "ssh -i dpb-key.pem ec2-user@${aws_instance.ledger.public_ip}"
      infra       = "ssh -i dpb-key.pem ec2-user@${aws_instance.infra.public_ip}"
      apps        = "ssh -i dpb-key.pem ec2-user@${aws_instance.apps.public_ip}"
      api_gateway = "ssh -i dpb-key.pem ec2-user@${aws_instance.gateway.public_ip}"
      postgres    = "ssh -i dpb-key.pem ec2-user@${aws_instance.postgres.public_ip}"
    },
    { for idx, ip in aws_instance.authorizer[*].public_ip : "authorizer_${idx + 1}" => "ssh -i dpb-key.pem ec2-user@${ip}" }
  )
}
