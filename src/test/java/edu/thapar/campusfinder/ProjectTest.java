package edu.thapar.campusfinder;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.*;
import edu.thapar.campusfinder.exception.ProjectException;
import edu.thapar.campusfinder.model.*;
import edu.thapar.campusfinder.service.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

public class ProjectTest {
  @TempDir Path temp;

  @Test
  void javaModelMatchesOriginalPythonFeaturesAndPredictions() throws Exception {
    var mapper = new ObjectMapper();
    var ml = new MlMatchingService();
    try (var in = getClass().getResourceAsStream("/model-fixtures.json")) {
      JsonNode fixtures = mapper.readTree(in);
      int index = 0;
      for (JsonNode fixture : fixtures) {
        Map<String, Object> a = mapper.convertValue(fixture.get("lost"), new TypeReference<>() {}),
            b = mapper.convertValue(fixture.get("found"), new TypeReference<>() {});
        a.put("type", "LOST");
        b.put("type", "FOUND");
        double[] actual = ml.features(a, b);
        for (int j = 0; j < 50; j++)
          assertEquals(
              fixture.path("features").get(j).asDouble(),
              actual[j],
              1e-9,
              "fixture " + index + " feature " + j);
        assertEquals(
            fixture.path("score").asDouble(),
            ml.compare(ItemReport.from(a), ItemReport.from(b)).score(),
            .00001,
            "score " + index);
        index++;
      }
      assertEquals(100, index);
    }
  }

  @Test
  void encapsulationRejectsOutsiderAndClosesOnlyRelatedReportAfterBothConfirm() {
    Handover h = new Handover("owner", "finder", "lost", "found", false, false);
    assertThrows(ProjectException.class, () -> h.confirm("outsider"));
    h.confirm("owner");
    assertFalse(h.isComplete());
    ItemReport report = ItemReport.from(new HashMap<>(Map.of("id", "lost", "type", "LOST")));
    assertThrows(ProjectException.class, () -> report.closeAfterVerifiedHandover(h));
    h.confirm("finder");
    report.closeAfterVerifiedHandover(h);
    assertEquals("CLOSED", report.getStatus());
    ItemReport unrelated =
        ItemReport.from(new HashMap<>(Map.of("id", "unrelated", "type", "FOUND")));
    assertThrows(ProjectException.class, () -> unrelated.closeAfterVerifiedHandover(h));
    assertThrows(ProjectException.class, () -> h.confirm("finder"));
  }

  @Test
  void polymorphismUsesTheActualReportType() {
    List<ItemReport> reports =
        List.of(ItemReport.from(Map.of("type", "LOST")), ItemReport.from(Map.of("type", "FOUND")));
    assertEquals(
        List.of("Last seen at", "Found at"),
        reports.stream().map(ItemReport::getLocationLabel).toList());
  }

  @Test
  void serializedDraftRestoresWithoutLeakingMutableFields() throws Exception {
    DraftService service = new DraftService(temp);
    var original = new HashMap<>(Map.of("title", "Phone", "type", "LOST"));
    service.save("owner", new ReportDraft(original));
    original.put("title", "Changed");
    assertEquals("Phone", service.restore("owner").getFields().get("title"));
    assertNull(service.restore("finder").getFields().get("title"));
    assertThrows(
        UnsupportedOperationException.class,
        () -> service.restore("owner").getFields().put("title", "Mutated"));
  }

  @Test
  void csvQuotesFieldsAndProtectsSpreadsheetFormulaCells() throws Exception {
    String csv =
        new String(
            new CsvExportService()
                .export(
                    List.of(
                        Map.of("title", "=1+1", "description", "a", "category", "Keys, other"))),
            java.nio.charset.StandardCharsets.UTF_8);
    assertTrue(csv.contains("\"'=1+1\""));
    assertTrue(csv.contains("\"Keys, other\""));
  }

  @Test
  void eventsReachTheirRegisteredJavaListener() throws Exception {
    var bus = new EventBus();
    List<String> received = new ArrayList<>();
    bus.subscribe(e -> received.add(e.type()));
    bus.publish(new EventBus.ProjectEvent("one", "REPORT_CREATED", "id=123"));
    assertEquals(List.of("REPORT_CREATED"), received);
  }
}
