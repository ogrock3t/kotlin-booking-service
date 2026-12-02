.DEFAULT_GOAL := help

.PHONY: help run up down logs status db infra build test test-integration check format clean user-security

help:
	@printf '%s\n' \
		'make run               Build and start the backend, PostgreSQL and Kafka' \
		'make up                Same as make run' \
		'make user-security     Prepare local user-service certificates and key pepper' \
		'make down              Stop containers and keep database and Kafka data' \
		'make logs              Follow application service logs' \
		'make status            Show container status' \
		'make db                Start PostgreSQL and prepare the users database' \
		'make infra             Start PostgreSQL and Kafka' \
		'make build             Build all executable JARs' \
		'make test              Run unit and REST controller tests' \
		'make test-integration  Run distributed integration tests (requires Docker)' \
		'make check             Run KtLint and all tests (requires Docker)' \
		'make format            Apply KtLint formatting' \
		'make clean             Remove Gradle build output'

run: user-security
	docker compose up --build -d --wait

user-security:
	sh docker/prepare-user-security.sh "$$(docker compose config --environment | sed -n 's/^USER_SECURITY_DIR=//p')"

up: run

down:
	docker compose down

logs:
	docker compose logs -f room-service user-service booking-service

status:
	docker compose ps

db:
	docker compose up -d --wait db
	docker compose run --rm --no-deps users-db-init

infra: db
	docker compose up -d --wait kafka

build:
	./gradlew :room-service:bootJar :user-service:bootJar :booking-service:bootJar

test:
	./gradlew test

test-integration:
	./gradlew :user-service:integrationTest :booking-service:integrationTest

check:
	./gradlew check :user-service:integrationTest :booking-service:integrationTest

format:
	./gradlew ktlintFormat

clean:
	./gradlew clean
