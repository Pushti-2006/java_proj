# Java features implemented in CampusFinder

The code images below are rendered directly from the named Java source files. Each snapshot records its original line numbers.

See [the complete PDF guide](Java-Features-Guide.pdf) for a single file containing explanations and code snapshots.

## 1. Encapsulation

**Meaning:** Keep data private and allow changes only through methods that enforce the rules.

**Implemented feature:** Handover confirmation flags are private. Only the signed-in owner or finder can confirm their own side. Reports close only after both confirmations, and the handover must refer to those reports.

**Demonstration:**

1. Open a matched conversation as the lost-item owner.
2. Confirm receipt: the case stays open until the finder confirms.
3. Switch to the finder account and confirm the return: both reports close.

**Source:** [model/Handover.java](../../src/main/java/edu/thapar/campusfinder/model/Handover.java#L25)

![Actual code snapshot: Encapsulation](code-snapshots/encapsulation.png)

**Viva explanation:** The handover state is private. Methods check the participant and both confirmations before allowing closure.

## 2. Inheritance

**Meaning:** A child class reuses common data and behaviour from a parent class.

**Implemented feature:** LostReport and FoundReport extend ItemReport. Shared report fields and validation live in the parent. Each child supplies its own type, location label and next action.

**Demonstration:**

1. Open Report Lost and Report Found to compare their fields.
2. Open My Reports to see the saved report type.
3. Show the extends ItemReport declaration and the shared parent class.

**Source:** [model/LostReport.java](../../src/main/java/edu/thapar/campusfinder/model/LostReport.java#L5)

![Actual code snapshot: Inheritance](code-snapshots/inheritance.png)

**Viva explanation:** LostReport and FoundReport inherit shared report data and validation, then provide their own behaviour.

## 3. Polymorphism

**Meaning:** The same method call can produce different behaviour depending on the actual object.

**Implemented feature:** The reports endpoint loops through ItemReport references. toMap() calls each subclass's overridden location label and next action. The matching comparison also calls two services through the same interface.

**Demonstration:**

1. Create one lost report and one found report under the same account.
2. Open My Reports: one says Last seen at; the other says Found at.
3. Open a match and compare matching methods to see another working example.

**Source:** [FeatureService.java](../../src/main/java/edu/thapar/campusfinder/FeatureService.java#L180)

![Actual code snapshot: Polymorphism](code-snapshots/polymorphism.png)

**Viva explanation:** One ItemReport reference can hold either subclass. The overridden methods are selected at runtime.

## 4. Abstraction & interfaces

**Meaning:** Expose the operation a caller needs while hiding the implementation steps.

**Implemented feature:** MatchingService defines compare(). The keyword matcher and the trained ML matcher implement it. The controller can use either without depending on its internal algorithm.

**Demonstration:**

1. Open Messages and select a conversation.
2. Click Compare matching.
3. Explain that the same compare() call runs each implementation and returns the same result structure.

**Source:** [service/MatchingService.java](../../src/main/java/edu/thapar/campusfinder/service/MatchingService.java#L6)

![Actual code snapshot: Abstraction & interfaces](code-snapshots/abstraction.png)

**Viva explanation:** The interface tells us what matching can do; the concrete classes decide how matching is calculated.

## 5. Method overloading

**Meaning:** Methods share a name but accept different parameter lists. Java selects the signature at compile time.

**Implemented feature:** FeatureRepository has searchReports overloads for keyword, keyword plus category, and keyword plus category and location. The website selects the appropriate signature.

**Demonstration:**

1. Open My Reports and search for phone.
2. Add a category, then add a location and search again.
3. Show the corresponding searchReports overloads in FeatureRepository.java.

**Source:** [repository/FeatureRepository.java](../../src/main/java/edu/thapar/campusfinder/repository/FeatureRepository.java#L72)

![Actual code snapshot: Method overloading](code-snapshots/overloading.png)

**Viva explanation:** The name stays searchReports, while the number of supplied filters selects a different method signature.

## 6. Constructor overloading

**Meaning:** Constructors initialize new objects. Different constructors allow different starting inputs.

**Implemented feature:** ReportDraft() creates a blank draft. ReportDraft(fields) creates one from the entered form. Both copy or initialize their internal data rather than exposing a mutable form map.

**Demonstration:**

1. Open a report form and restore a draft before saving one.
2. Enter details and click Save draft.
3. Restore again to get the initialized draft.

**Source:** [model/ReportDraft.java](../../src/main/java/edu/thapar/campusfinder/model/ReportDraft.java#L6)

![Actual code snapshot: Constructor overloading](code-snapshots/constructors.png)

**Viva explanation:** We can create a blank ReportDraft or one initialized from submitted form fields using overloaded constructors.

## 7. Exception handling

**Meaning:** Detect a problem and return an understandable response instead of an uncontrolled failure.

**Implemented feature:** ItemReport validates required fields and dates. ProjectException carries the appropriate response status. The HTTP controller catches errors and returns a message to the website.

**Demonstration:**

1. Open a lost-item form.
2. Submit it with an empty title or description.
3. The Java validation message appears and the form stays available for correction.

**Source:** [model/ItemReport.java](../../src/main/java/edu/thapar/campusfinder/model/ItemReport.java#L48)

![Actual code snapshot: Exception handling](code-snapshots/exceptions.png)

**Viva explanation:** Java rejects invalid data through an exception; the controller handles it and the page displays the message.

## 8. Collections & generics

**Meaning:** Typed collections store and organize multiple values or objects.

**Implemented feature:** The keyword matcher uses Set<String> to keep unique words, TreeSet for ordered shared words, and set intersection/union for its Jaccard comparison. Elsewhere List<ItemReport> and Map<String,Integer> organize reports and category counts.

**Demonstration:**

1. Open a match and compare matching methods.
2. Read the unique shared terms in the keyword result.
3. Show retainAll and addAll in the matcher implementation.

**Source:** [service/BasicMatchingService.java](../../src/main/java/edu/thapar/campusfinder/service/BasicMatchingService.java#L16)

![Actual code snapshot: Collections & generics](code-snapshots/collections.png)

**Viva explanation:** Sets remove duplicate words and make shared-word comparison straightforward; generics keep the element types explicit.

## 9. JDBC & transactions

**Meaning:** JDBC connects Java to a database. A transaction makes related updates succeed or roll back together.

**Implemented feature:** SQLite persistence uses Connection, PreparedStatement and ResultSet. Handover confirmation, report closure and superseding competing matches are committed in one JDBC transaction.

**Demonstration:**

1. Save a report and refresh the website: it remains available.
2. Complete both sides of a handover.
3. Both related report statuses change together; the tests also exercise rollback.

**Source:** [FeatureService.java](../../src/main/java/edu/thapar/campusfinder/FeatureService.java#L260)

![Actual code snapshot: JDBC & transactions](code-snapshots/jdbc.png)

**Viva explanation:** The handover changes are grouped in one transaction so the database does not save only half the result.

## 10. File handling & CSV

**Meaning:** Java streams and writers read or write files and other output streams.

**Implemented feature:** CsvExportService uses a BufferedWriter to generate a quoted CSV. The website downloads the user's own reports. Logging and draft storage also write local files.

**Demonstration:**

1. Open My Reports.
2. Click Export CSV and open the downloaded file.
3. It includes type, title, category, location, date and status.

**Source:** [service/CsvExportService.java](../../src/main/java/edu/thapar/campusfinder/service/CsvExportService.java#L8)

![Actual code snapshot: File handling & CSV](code-snapshots/files.png)

**Viva explanation:** The export is generated by a Java buffered writer, with quoted fields and protection against spreadsheet formulas.

## 11. Serialization & restoration

**Meaning:** Serialization saves an object as bytes. Deserialization reconstructs it later.

**Implemented feature:** ReportDraft implements Serializable. DraftService writes it with ObjectOutputStream and reads it with ObjectInputStream. Draft files are separated by user, and a deserialization allowlist limits the accepted classes.

**Demonstration:**

1. Start a report and click Save draft.
2. Navigate away or restart the application.
3. Open a report form and click Restore draft.

**Source:** [service/DraftService.java](../../src/main/java/edu/thapar/campusfinder/service/DraftService.java#L22)

![Actual code snapshot: Serialization & restoration](code-snapshots/serialization.png)

**Viva explanation:** We serialize the ReportDraft object to a private server-side file and deserialize it to restore the form.

## 12. Logging & Java events

**Meaning:** Logging records application activity. Event handling runs registered code when an event occurs.

**Implemented feature:** The Java EventBus publishes successful actions. A listener writes each event to java.util.logging and the SQLite activity table. Browser clicks use JavaScript; this Java event bus handles backend domain events.

**Demonstration:**

1. Save a draft or compare matching methods.
2. Open My Reports, choose Activity history, and find the new event.
3. Show the registered Java listener and the log file in the local data directory.

**Source:** [FeatureService.java](../../src/main/java/edu/thapar/campusfinder/FeatureService.java#L36)

![Actual code snapshot: Logging & Java events](code-snapshots/logging.png)

**Viva explanation:** A Java listener reacts to a domain event and records it in the log and activity table.

## 13. Packages & Maven

**Meaning:** Packages group related classes. Maven resolves libraries, runs tests and packages the application.

**Implemented feature:** The project separates model, service, repository and exception packages. Maven builds one runnable JAR containing the web server, original frontend assets, Java services and fitted ML parameters.

**Demonstration:**

1. Open the source folder and explain each package.
2. Run mvn test to execute the checks.
3. Run mvn package, then start the generated JAR.

**Source:** [FeatureService.java](../../src/main/java/edu/thapar/campusfinder/FeatureService.java#L6)

![Actual code snapshot: Packages & Maven](code-snapshots/structure.png)

**Viva explanation:** The package structure separates responsibilities, and Maven builds and tests the same application consistently.
