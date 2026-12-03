# Java features in the website

The backend and ML inference run in Java. Javalin serves the original HTML/CSS/JavaScript interface. There is no Python process bridge and no separate Java-learning tab.

| Concept | Implementation | Demonstration |
| --- | --- | --- |
| Encapsulation | Handover keeps private flags; confirm/revoke check the participant. ItemReport.closeAfterVerifiedHandover requires both confirmations and the correct report. Direct status edits are rejected. | Resolve as one participant, then the other; closure requires both. |
| Inheritance | LostReport and FoundReport extend abstract ItemReport, sharing fields/validation. | Existing forms and report cards. |
| Polymorphism | Parent references dispatch to subclass labels; both matching classes implement MatchingService. | Last seen at / Found at; Compare matching. |
| Abstraction | MatchingService exposes compare() without exposing its algorithms to the caller. | Compare keyword and trained-model results. |
| Method overloading | FeatureRepository.searchReports accepts different filter combinations. | Keyword, category and location search. |
| Constructor overloading | Blank and form-initialized ReportDraft constructors. | Save/restore an unfinished report. |
| Exceptions | ProjectException and the Java HTTP mapper return readable validation/permission errors. | Submit a whitespace-only title. |
| Collections/generics | Typed lists/maps organize records; sets calculate unique shared terms. | Results and matching evidence. |
| JDBC | Prepared statements persist records in SQLite. | Retrieve a report after restart. |
| Transactions | Item closures and chat resolution commit together; a forced-failure test checks rollback. | Two-person handover. |
| File handling | BufferedWriter exports CSV; Java streams handle media. | Export CSV and attach a photo. |
| Serialization | Serializable ReportDraft, filtered object input/output streams. | Save draft / Restore draft. |
| Logging/events | EventBus notifies a listener that records actions in Java logs and SQLite. | Activity history. |
| Packages/Maven | model, service, repository and exception packages; one runnable server JAR and Java tests. | Source layout and mvnw.cmd test. |

The screen shows behaviour. The Java source and tests establish which concept implements it.

- [PDF with explanations and code snapshots](docs/java-features/Java-Features-Guide.pdf)
- [Detailed guide](docs/java-features/JAVA_FEATURES.md)
- [Java source](src/main/java/edu/thapar/campusfinder)
- [Java tests](src/test/java/edu/thapar/campusfinder)

The historical fitted model runs in Java and can be checked with EvaluateModel. Its synthetic-data metrics are not a new real-campus benchmark.
