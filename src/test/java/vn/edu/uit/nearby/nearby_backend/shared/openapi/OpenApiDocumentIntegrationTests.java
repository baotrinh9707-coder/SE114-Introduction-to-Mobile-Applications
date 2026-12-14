package vn.edu.uit.nearby.nearby_backend.shared.openapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import io.swagger.v3.oas.annotations.media.Schema;
import vn.edu.uit.nearby.nearby_backend.support.IntegrationTest;

@IntegrationTest
class OpenApiDocumentIntegrationTests {

	private static final String LOGIN = "$.paths['/api/v1/auth/login'].post.responses";

	/**
	 * Suffixed ids already published in {@code docs/api/openapi.yml} before 2026-12-01.
	 * Renaming them would break generated clients, so they stay; no new one may appear.
	 */
	private static final List<String> PUBLISHED_SUFFIXED_IDS = List.of("completeUpload_1", "requestUploadUrl_1",
			"list_1", "detail_1", "status_1");

	@Autowired
	MockMvc mvc;

	@Test
	void documentedErrorsCarryTheProblemDetailBodyAndTheirCodes() throws Exception {
		mvc.perform(get("/v3/api-docs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath(LOGIN + "['429'].description", containsString("LOGIN_LOCKED")))
			.andExpect(jsonPath(LOGIN + "['429'].content['application/problem+json'].schema['$ref']")
				.value("#/components/schemas/Problem"))
			.andExpect(jsonPath(LOGIN + "['400'].description", containsString("VALIDATION_FAILED")))
			.andExpect(jsonPath("$.components.schemas.Problem.required", hasItems("code", "status")));
	}

	@Test
	void protectedEndpointsDocument401AndPublicOnesDoNot() throws Exception {
		mvc.perform(get("/v3/api-docs"))
			.andExpect(jsonPath("$.paths['/api/v1/users/me'].get.responses['401'].description",
					containsString("UNAUTHENTICATED")))
			.andExpect(jsonPath("$.paths['/api/v1/users/{userId}'].get.responses['401']").doesNotExist());
	}

	@Test
	void yamlVersionIsPublicForFrontendTooling() throws Exception {
		mvc.perform(get("/v3/api-docs.yaml")).andExpect(status().isOk());
	}

	@Test
	void operationIdsAreStableAcrossModules() throws Exception {
		String document = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
		List<String> operationIds = JsonPath.read(document, "$.paths..operationId");

		assertThat(operationIds).doesNotHaveDuplicates();
		assertThat(operationIds).filteredOn(id -> id.matches(".*_\\d+$"))
			.as("a suffix like list_1 renames a generated client method when another module "
					+ "adds an operation of the same name; give the new operation an explicit operationId")
			.isSubsetOf(PUBLISHED_SUFFIXED_IDS);
	}

	@Test
	void everyOperationDocumentsItsSuccessResponse() throws Exception {
		String document = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
		Map<String, Map<String, Map<String, Object>>> paths = JsonPath.read(document, "$.paths");

		List<String> withoutSuccess = paths.entrySet()
			.stream()
			.flatMap(path -> path.getValue()
				.entrySet()
				.stream()
				.filter(operation -> successCodes(operation.getValue()).isEmpty())
				.map(operation -> operation.getKey().toUpperCase() + " " + path.getKey()))
			.sorted()
			.toList();

		assertThat(withoutSuccess)
			.as("springdoc drops the return-type response of a method that declares an @ApiResponse unless "
					+ "it also has @ResponseStatus; add @ApiResponse(responseCode = \"200\", description = \"OK\", "
					+ "useReturnTypeSchema = true) so generated clients get the response type")
			.isEmpty();
	}

	@Test
	void successBodiesAreJsonUnlessTheEndpointSaysOtherwise() throws Exception {
		String document = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();

		List<String> wildcard = JsonPath.read(document, "$.paths..responses['200','201'].content['*/*']");
		assertThat(wildcard).as("springdoc.default-produces-media-type keeps generated clients typed").isEmpty();
		mvc.perform(get("/v3/api-docs"))
			.andExpect(jsonPath("$.paths['/api/v1/admin/reports'].get.responses['200'].content['application/json']"
					+ ".schema['$ref']")
				.value("#/components/schemas/CursorPageQueueItem"))
			.andExpect(jsonPath("$.paths['/api/v1/admin/payouts/batches/{batchRef}/csv'].get.responses['200']"
					+ ".content['text/csv']")
				.exists());
	}

	@SuppressWarnings("unchecked")
	private static List<String> successCodes(Map<String, Object> operation) {
		Map<String, Object> responses = (Map<String, Object>) operation.getOrDefault("responses", Map.of());
		return responses.keySet().stream().filter(code -> code.startsWith("2")).toList();
	}

	@Test
	void webSchemasHaveUniqueNamesSoNoneIsSilentlyReplaced() {
		JavaClasses classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
			.importPackages("vn.edu.uit.nearby.nearby_backend");

		Map<String, List<String>> byName = classes.stream()
			.filter(c -> c.getPackageName().contains(".web"))
			.filter(c -> c.isRecord() || c.isEnum())
			.collect(Collectors.groupingBy(OpenApiDocumentIntegrationTests::schemaName,
					Collectors.mapping(JavaClass::getName, Collectors.toList())));

		assertThat(byName)
			.as("springdoc names a schema by its simple class name and keeps only one per name; "
					+ "set @Schema(name = ...) on one of them")
			.allSatisfy((name, owners) -> assertThat(owners).as(name).hasSize(1));
	}

	private static String schemaName(JavaClass type) {
		return type.tryGetAnnotationOfType(Schema.class)
			.map(Schema::name)
			.filter(name -> !name.isBlank())
			.orElse(type.getSimpleName());
	}

}
