package vn.edu.uit.nearby.nearby_backend.moderation.web;

import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import vn.edu.uit.nearby.nearby_backend.moderation.application.EvidenceImageService;
import vn.edu.uit.nearby.nearby_backend.moderation.application.EvidenceImageService.EvidenceImageView;
import vn.edu.uit.nearby.nearby_backend.moderation.application.EvidenceImageService.UploadTicket;
import vn.edu.uit.nearby.nearby_backend.moderation.web.ModerationRequests.UploadEvidenceImage;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ApiPaths;
import vn.edu.uit.nearby.nearby_backend.shared.security.CurrentUser;

/**
 * Evidence photos of a report (A34) or a dispute (A35): upload to a presigned URL, then
 * complete; the server re-encodes to WebP without EXIF/GPS (plan D9, NFR-31).
 */
@Tag(name = "Evidence images", description = "Up to 3 photos per report or dispute (FR-MD-01, FR-MD-03; plan D9)")
@RestController
@RequestMapping(ApiPaths.EVIDENCE_IMAGES_BASE)
public class EvidenceImageController {

	private final EvidenceImageService images;

	public EvidenceImageController(EvidenceImageService images) {
		this.images = images;
	}

	@Operation(operationId = "requestEvidenceImageUpload",
			summary = "A presigned PUT URL under the private evidence-incoming/ prefix")
	@PostMapping("/upload-url")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "INVALID_IMAGE: not JPEG, PNG or WebP, or over image.max_bytes = 5 242 880")
	public UploadTicket requestUploadUrl(@Valid @RequestBody UploadEvidenceImage request) {
		return images.requestUpload(CurrentUser.requireId(), request.contentType(), request.sizeBytes());
	}

	@Operation(operationId = "completeEvidenceImageUpload",
			summary = "Upload done: the photo is checked and cleaned now; READY or REJECTED. Safe to repeat.")
	@PostMapping("/{imageId}/complete")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "INVALID_IMAGE: nothing uploaded, not an image or over the limit (now REJECTED)")
	@ApiResponse(responseCode = "404", description = "IMAGE_NOT_FOUND: not one of the caller's photos")
	public EvidenceImageView complete(@PathVariable UUID imageId) {
		return images.completeUpload(CurrentUser.requireId(), imageId);
	}

	@Operation(operationId = "getEvidenceImage", summary = "Status and a short-lived link of one of my photos")
	@GetMapping("/{imageId}")
	@ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "404", description = "IMAGE_NOT_FOUND: not one of the caller's photos")
	public EvidenceImageView status(@PathVariable UUID imageId) {
		return images.view(CurrentUser.requireId(), imageId);
	}

}
