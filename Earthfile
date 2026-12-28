VERSION 0.8

# Docker images for cardano-rosetta-java, built from the existing Dockerfiles.
#
# Tag names and registry selection come from cf-gha-baseline
# (cardano-foundation/cf-gha-workflows) in CI:
#   DOCKER_REGISTRIES_FILTERED     - registries to push to
#   EARTH_DOCKER_IMAGES_EXTRA_TAGS - tag / branch / PR specific tags
# functions+DOCKER_TAG_N_PUSH tags (and with --PUSH=true pushes) <registry>/<name>:<tag>.
#
# api and indexer take their tags from DOCKER_IMAGES_EXTRA_TAGS. The component images
# (cardano-node, mithril, postgres) are tagged <version>_<revision> from .env.docker-compose
# (e.g. 11.1.3_1, #918) instead, so a Rosetta release does not retag them.
#
# Local build, no push:
#   earth +postgres
#   earth --platform=linux/amd64 +all   # api and indexer download an x86-64 JDK
#   earth +all --DOCKER_IMAGES_TARGETS="api indexer"

IMPORT --allow-privileged github.com/cardano-foundation/cf-gha-workflows/./earthfiles/functions:60239b9cd70ed4c255c9863079bbb0a31639b709 AS functions

ARG --global DOCKER_IMAGE_PREFIX="cardano-rosetta-java"
ARG --global DOCKER_IMAGES_TARGETS="api indexer cardano-node mithril postgres"
ARG --global PUSH=false
ARG --global DOCKER_REGISTRIES="docker.io/cardanofoundation"
ARG --global DOCKER_IMAGES_EXTRA_TAGS=""

all:
  LOCALLY
  FOR image_target IN $DOCKER_IMAGES_TARGETS
    BUILD +$image_target --PUSH=$PUSH
  END

api:
  DO +BUILD_N_PUSH --IMAGE=api --DOCKERFILE=api/Dockerfile --TAGS="${DOCKER_IMAGES_EXTRA_TAGS}"

indexer:
  DO +BUILD_N_PUSH --IMAGE=indexer --DOCKERFILE=yaci-indexer/Dockerfile --TAGS="${DOCKER_IMAGES_EXTRA_TAGS}"

cardano-node:
  LOCALLY
  LET TAG="$(./.github/scripts/component_image_tag.sh CARDANO_NODE_VERSION CARDANO_NODE_IMAGE_REVISION)"
  DO +BUILD_N_PUSH --IMAGE=cardano-node --DOCKERFILE=docker/dockerfiles/node/Dockerfile --TAGS="${TAG}"

mithril:
  LOCALLY
  LET TAG="$(./.github/scripts/component_image_tag.sh MITHRIL_VERSION MITHRIL_IMAGE_REVISION)"
  DO +BUILD_N_PUSH --IMAGE=mithril --DOCKERFILE=docker/dockerfiles/mithril/Dockerfile --TAGS="${TAG}"

postgres:
  LOCALLY
  LET TAG="$(./.github/scripts/component_image_tag.sh PG_VERSION_TAG PG_IMAGE_REVISION)"
  DO +BUILD_N_PUSH --IMAGE=postgres --DOCKERFILE=docker/dockerfiles/postgres/Dockerfile --TAGS="${TAG}"

# Builds DOCKERFILE (context: repo root, as in docker compose and the current CI) and
# tags it as ${DOCKER_IMAGE_PREFIX}-${IMAGE}:<tag> for every tag in TAGS.
BUILD_N_PUSH:
  FUNCTION
  ARG --required IMAGE
  ARG --required DOCKERFILE
  ARG TAGS
  LET DOCKER_IMAGE_NAME=${DOCKER_IMAGE_PREFIX}-${IMAGE}
  WAIT
    FROM DOCKERFILE -f ${DOCKERFILE} .
  END
  WAIT
    SAVE IMAGE ${DOCKER_IMAGE_NAME}:latest
  END
  DO functions+DOCKER_TAG_N_PUSH \
    --PUSH=$PUSH \
    --DOCKER_IMAGE_NAME=${DOCKER_IMAGE_NAME} \
    --DOCKER_IMAGES_EXTRA_TAGS="${TAGS}" \
    --DOCKER_REGISTRIES="${DOCKER_REGISTRIES}"
