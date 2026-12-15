#!/usr/bin/env bash
set -euo pipefail

# ==============================================================================
# TradeDash Multi-Container Startup & Initialization Script
# Orchestrates PostgreSQL, Backend (JVM/Hexagonal), and Frontend (React/Nginx)
# ==============================================================================

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

# Colors for output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

log_info()    { echo -e "${BLUE}[INFO]${NC} $1"; }
log_success() { echo -e "${GREEN}[OK]${NC} $1"; }
log_warn()    { echo -e "${YELLOW}[WARN]${NC} $1"; }
log_error()   { echo -e "${RED}[ERROR]${NC} $1"; }

usage() {
  cat <<EOF
Usage: ./startup.sh [OPTIONS]

Options:
  --build         Force rebuild of backend and frontend Docker images
  --recreate      Force recreate containers even if configuration hasn't changed
  --down          Stop and remove all TradeDash containers
  --logs          Tail logs after starting containers
  --help          Show this help message
EOF
}

FORCE_BUILD=false
FORCE_RECREATE=false
ACTION="up"
TAIL_LOGS=false

for arg in "$@"; do
  case $arg in
    --build)
      FORCE_BUILD=true
      shift
      ;;
    --recreate)
      FORCE_RECREATE=true
      shift
      ;;
    --down)
      ACTION="down"
      shift
      ;;
    --logs)
      TAIL_LOGS=true
      shift
      ;;
    --help|-h)
      usage
      exit 0
      ;;
    *)
      log_error "Unknown option: $arg"
      usage
      exit 1
      ;;
  esac
done

# 1. Verify Docker & Docker Compose
if ! command -v docker >/dev/null 2>&1; then
  log_error "Docker is not installed or not in PATH."
  exit 1
fi

if ! docker info >/dev/null 2>&1; then
  log_error "Docker daemon is not running. Please start Docker Desktop or the Docker service."
  exit 1
fi

if docker compose version >/dev/null 2>&1; then
  COMPOSE_CMD="docker compose"
elif command -v docker-compose >/dev/null 2>&1; then
  COMPOSE_CMD="docker-compose"
else
  log_error "Docker Compose is not available."
  exit 1
fi

if [ "$ACTION" = "down" ]; then
  log_info "Stopping and removing TradeDash containers..."
  $COMPOSE_CMD down
  log_success "All containers stopped."
  exit 0
fi

# 2. Ensure .env file exists
if [ ! -f ".env" ]; then
  if [ -f ".env.example" ]; then
    log_warn ".env not found. Creating .env from .env.example..."
    cp .env.example .env
  else
    log_warn ".env not found. Generating default .env template..."
    cat <<EOF > .env
# PostgreSQL Configuration
POSTGRES_DB=tradedash
POSTGRES_USER=tradedash
POSTGRES_PASSWORD=tradedash_secret

# Backend Configuration
SERVER_PORT=8080
BASE_CURRENCY=EUR

# Interactive Brokers (IBKR) Flex Web Service
IBKR_FLEX_TOKEN=your_ibkr_flex_token_here
IBKR_FLEX_QUERY_ID=your_ibkr_query_id_here

# Trading 212 Public API
T212_API_KEY=your_t212_api_key_here
T212_API_SECRET=your_t212_api_secret_here
T212_ENVIRONMENT=live

# Frontend Configuration
FRONTEND_PORT=3000
VITE_API_BASE_URL=/api
EOF
  fi
  log_warn "Please update .env with your actual IBKR and Trading 212 API credentials."
fi

# 3. Verify required project files exist before building
REQUIRED_FILES=("docker-compose.yml" "backend/Dockerfile" "frontend/Dockerfile")
MISSING_FILES=()

for file in "${REQUIRED_FILES[@]}"; do
  if [ ! -f "$file" ]; then
    MISSING_FILES+=("$file")
  fi
done

if [ ${#MISSING_FILES[@]} -ne 0 ]; then
  log_error "Missing required container files:"
  for mf in "${MISSING_FILES[@]}"; do
    echo "  - $mf"
  done
  log_info "Run Claude Code first to scaffold the backend, frontend, and docker-compose.yml files."
  exit 1
fi

# 4. Build images if missing or --build is specified
BACKEND_IMAGE=$(docker images -q tradedash-backend 2>/dev/null || true)
FRONTEND_IMAGE=$(docker images -q tradedash-frontend 2>/dev/null || true)

COMPOSE_UP_FLAGS=("-d")

if [ "$FORCE_BUILD" = true ] || [ -z "$BACKEND_IMAGE" ] || [ -z "$FRONTEND_IMAGE" ]; then
  log_info "Building missing or requested Docker images (backend & frontend)..."
  COMPOSE_UP_FLAGS+=("--build")
else
  log_info "Existing Docker images found. Skipping rebuild (use --build to force rebuild)."
fi

if [ "$FORCE_RECREATE" = true ]; then
  COMPOSE_UP_FLAGS+=("--force-recreate")
fi

# 5. Start PostgreSQL, Backend, and Frontend containers
log_info "Starting PostgreSQL, Backend, and Frontend containers..."
$COMPOSE_CMD up "${COMPOSE_UP_FLAGS[@]}"

# 6. Wait for service health checks
log_info "Waiting for services to become healthy..."

wait_for_url() {
  local name="$1"
  local url="$2"
  local max_attempts=30
  local attempt=1

  while [ $attempt -le $max_attempts ]; do
    if curl -fsS "$url" >/dev/null 2>&1; then
      log_success "$name is up and responding ($url)"
      return 0
    fi
    sleep 2
    attempt=$((attempt + 1))
  done

  log_warn "$name did not respond within $((max_attempts * 2))s at $url (check logs with: $COMPOSE_CMD logs -f)"
  return 1
}

# Load ports from .env if set
set -a
# shellcheck disable=SC1091
source .env
set +a

BACKEND_PORT="${SERVER_PORT:-8080}"
WEB_PORT="${FRONTEND_PORT:-3000}"

wait_for_url "Backend API" "http://localhost:${BACKEND_PORT}/actuator/health" || true
wait_for_url "Frontend Web" "http://localhost:${WEB_PORT}" || true

echo ""
log_success "TradeDash stack is initialized!"
echo -e "  ${GREEN}Frontend Dashboard:${NC} http://localhost:${WEB_PORT}"
echo -e "  ${GREEN}Backend API / Swagger:${NC} http://localhost:${BACKEND_PORT}/swagger-ui.html"
echo -e "  ${GREEN}PostgreSQL:${NC}           localhost:5432 (DB: ${POSTGRES_DB:-tradedash})"
echo ""

if [ "$TAIL_LOGS" = true ]; then
  $COMPOSE_CMD logs -f
fi
