
# CRM Bulk Import API

A production-oriented backend application for importing customer data from CSV files into a CRM system.

The application provides asynchronous CSV processing, configurable field mapping, validation, retry handling, and recovery mechanisms to support reliable bulk imports.

## Key Features

- CSV file upload and validation
- Configurable CSV-to-CRM field mapping
- Asynchronous import processing using AWS SQS
- File storage using AWS S3
- Batch processing and checkpoint-based recovery
- Idempotency support to prevent duplicate import requests
- Automatic retry with exponential backoff
- Dead-letter queue handling
- Expired worker lease detection and job recovery
- REST APIs with request validation
- Database schema management using Flyway
- Integration and unit testing

## Technology Stack

- Java 21
- Spring Boot
- Spring Data JPA
- MySQL 8
- Flyway
- AWS S3
- AWS SQS
- Maven
- Docker
- Testcontainers
- GitHub Actions

## Architecture

CSV Upload API
|
v
Import Job Database
|
v
Outbox Publisher
|
v
AWS SQS
|
v
SQS Consumer
|
v
CSV Batch Processor
|
v
MySQL Customer Records

AWS S3 stores uploaded CSV files.

## Local Development

### Prerequisites

- Java 21
- Maven
- MySQL 8
- Docker (for Testcontainers integration tests)

### Database Configuration

Create the database:

```sql
CREATE DATABASE crm_import;
```

Configure the database connection in `application.properties`.

### Run the application

```bash
mvn spring-boot:run
```

The API runs on:

http://localhost:8081

## Testing

Run the complete test suite:

```bash
mvn clean verify
```

The project uses unit tests, repository integration tests, and Testcontainers for database integration testing.

## Continuous Integration

GitHub Actions runs the Maven verification workflow on pushes and pull requests targeting the main branch.

The workflow uses Java 21 and a MySQL service container.

## AWS Infrastructure

The application integrates with:

- Amazon S3 for CSV file storage
- Amazon SQS for asynchronous job processing
- Amazon SQS Dead-Letter Queue for failed message handling
- Amazon ECS Fargate for containerized application deployment
- Amazon RDS MySQL for persistent storage
- Application Load Balancer for incoming traffic
- Amazon CloudWatch for monitoring and logs

## API Documentation

Swagger UI:

http://localhost:8081/swagger-ui/index.html

## Configuration and Security

Keep AWS credentials, JWT secrets, and database passwords outside source control.

Use environment variables or deployment-specific configuration for sensitive values.

Never commit production credentials to GitHub.
