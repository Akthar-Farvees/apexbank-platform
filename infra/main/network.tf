data "aws_availability_zones" "available" {
  state = "available"
}

locals {
  vpc_cidr = "10.20.0.0/16"
  azs      = slice(data.aws_availability_zones.available.names, 0, 2)
}

resource "aws_vpc" "main" {
  cidr_block           = local.vpc_cidr
  enable_dns_support   = true
  enable_dns_hostnames = true

  tags = { Name = "apexbank" }
}

resource "aws_internet_gateway" "main" {
  vpc_id = aws_vpc.main.id

  tags = { Name = "apexbank" }
}

# Public: 10.20.0.0/24 and 10.20.1.0/24. Nothing gets a public IP just by being here.
resource "aws_subnet" "public" {
  count = 2

  vpc_id            = aws_vpc.main.id
  cidr_block        = cidrsubnet(local.vpc_cidr, 8, count.index)
  availability_zone = local.azs[count.index]

  tags = { Name = "apexbank-public-${local.azs[count.index]}" }
}

# Private: 10.20.10.0/24 and 10.20.11.0/24.
resource "aws_subnet" "private" {
  count = 2

  vpc_id            = aws_vpc.main.id
  cidr_block        = cidrsubnet(local.vpc_cidr, 8, count.index + 10)
  availability_zone = local.azs[count.index]

  tags = { Name = "apexbank-private-${local.azs[count.index]}" }
}

resource "aws_route_table" "public" {
  vpc_id = aws_vpc.main.id

  tags = { Name = "apexbank-public" }
}

resource "aws_route" "public_internet" {
  route_table_id         = aws_route_table.public.id
  destination_cidr_block = "0.0.0.0/0"
  gateway_id             = aws_internet_gateway.main.id
}

resource "aws_route_table_association" "public" {
  count = 2

  subnet_id      = aws_subnet.public[count.index].id
  route_table_id = aws_route_table.public.id
}

# One table for both private subnets; its default route (to the NAT instance) is added by the module below.
resource "aws_route_table" "private" {
  vpc_id = aws_vpc.main.id

  tags = { Name = "apexbank-private" }
}

resource "aws_route_table_association" "private" {
  count = 2

  subnet_id      = aws_subnet.private[count.index].id
  route_table_id = aws_route_table.private.id
}

# ONE NAT instance for both AZs: cheap, and a single point of failure (ADR-0008).
module "fck_nat" {
  source  = "RaJiska/fck-nat/aws"
  version = "1.6.1"

  name              = "apexbank-nat"
  vpc_id            = aws_vpc.main.id
  subnet_id         = aws_subnet.public[0].id
  instance_type     = "t4g.micro"
  encryption        = true
  attach_ssm_policy = false
  ha_mode           = false

  update_route_tables = true
  route_tables_ids    = { private = aws_route_table.private.id }

  depends_on = [aws_internet_gateway.main]
}

# Free: S3 traffic (including ECR image layers) skips the NAT instance.
resource "aws_vpc_endpoint" "s3" {
  vpc_id            = aws_vpc.main.id
  service_name      = "com.amazonaws.ap-southeast-2.s3"
  vpc_endpoint_type = "Gateway"
  route_table_ids   = [aws_route_table.private.id]

  tags = { Name = "apexbank-s3" }
}
