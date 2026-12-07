# CloudStream Desktop - Initial Setup Specification

## Status

ready-for-human

## Overview

This is an initial issue tracker setup for the CloudStream Desktop specification repository.

## Context

CloudStream Desktop is a specification/planning repository for building a desktop application that ports the CloudStream Android app to Linux and Windows using Kotlin Multiplatform and Compose Multiplatform.

## Completed Work

1. Repository set up as specification-only space with DOC.md (1774 lines)
2. Issue tracker initialized under `.scratch/`
3. GLOSSARY.md created with domain terms
4. docs/adr/ directory created with initial ADR-0001

## Remaining Work

- Review and refactor DOC.md into structured ADRs
- Set up initial Kotlin/JVM project structure
- Audit upstream CloudStream repository
- Create implementation milestones
- Begin incremental port following upstream-first approach

## References

- Main spec: DOC.md
- Upstream project: https://github.com/recloudstream/cloudstream
- Target platforms: Linux, Windows
- Tech stack: Kotlin/JVM, Compose Multiplatform, Gradle Kotlin DSL