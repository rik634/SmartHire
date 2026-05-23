# SmartHire
Event-driven AI recruiting agent

## Overview
SmartHire is an automated recruiting platform that leverages AI agents to streamline the hiring process. By using an event-driven architecture, the system ensures that resume processing, candidate evaluation, and communication happen asynchronously and at scale.

## Core Concepts
- **Event-Driven:** Uses an asynchronous messaging pattern to decouple the resume ingestion from the AI analysis.
- **AI Agents:** Specialized LLM-powered workers that handle tasks like resume parsing, skill matching, and interview screening.
- **Persistence:** Stores structured candidate profiles and evaluation scores for recruiter review.

## Technical Stack
- **Language:** Java (IntelliJ IDEA project)
- **AI Orchestration:** LangChain4j (Agents & LLM interaction)
- **AI Infrastructure:** Spring AI (PDF Parsing & Vector Store)
- **Messaging:** Apache Kafka (Asynchronous event pipeline)
- **Database:** PostgreSQL with pgvector (Relational + Vector storage)
- **Caching:** Redis (Evaluation result caching)

## System Flow
1. **Resume Submission:** User uploads a resume via the API/Frontend.
2. **Event Dispatch:** A `CandidateApplied` event is emitted.
3. **AI Processing:** 
   - **Parser Agent:** Extracts name, contact info, and experience.
   - **Scoring Agent:** Compares candidate data against active Job Descriptions.
4. **Notification:** Results are published, and the recruiter dashboard is updated.

## Project Structure
```text
src/
├── main/
│   ├── java/com/smarthire/
│   │   ├── agents/      # AI logic and LLM prompts
│   │   ├── events/      # Event definitions and consumers
│   │   ├── models/      # Data entities
│   │   └── service/     # Business logic
└── resources/           # Configuration files
```

## Getting Started
1. Configure your API keys in `application.properties`.
2. Start the messaging broker.
3. Run `SmartHireApplication.java`.
