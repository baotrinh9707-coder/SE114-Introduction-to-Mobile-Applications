package vn.edu.uit.nearby.nearby_backend.moderation.application;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.extern.slf4j.Slf4j;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.EvidenceImageStore;
import vn.edu.uit.nearby.nearby_backend.moderation.infrastructure.EvidenceImageStore.EvidenceImageRow;
import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.constant.StorageKeyPrefixes;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.error.ResourceNotFoundException;
import vn.edu.uit.nearby.nearby_backend.shared.error.UnprocessableRequestException;
import vn.edu.uit.nearby.nearby_backend.shared.image.ImageFormat;
import vn.edu.uit.nearby.nearby_backend.shared.image.ImageRejectReason;
import vn.edu.uit.nearby.nearby_backend.shared.image.ImageTranscoder;
import vn.edu.uit.nearby.nearby_backend.shared.image.ImageTranscoder.TranscodedImage;
import vn.edu.uit.nearby.nearby_backend.shared.image.UnusableImageException;
import vn.edu.uit.nearby.nearby_backend.shared.storage.ImageStorage;
import vn.edu.uit.nearby.nearby_backend.shared.storage.ImageStorage.PresignedUrl;
import vn.edu.uit.nearby.nearby_backend.shared.storage.ImageStorage.StoredObject;
import vn.edu.uit.nearby.nearby_backend.shared.storage.ImageUploadPolicy;

/**
 * Evidence photos of reports and disputes (FR-MD-01 "≤ 3 ảnh", FR-MD-07; plan D9): a
 * presigned upload, then upload-complete cleans the photo at once (type checked from the
 * bytes, re-encoded as WebP without EXIF or GPS, NFR-31), so the key a report stores is
 * already "đã làm sạch". Only the uploader and moderators ever get a link.
 */
@Slf4j
@Service
@Transactional
public class EvidenceImageService {

	static final String WEBP_CONTENT_TYPE = "image/webp";

	static final String REPORT = "REPORT";

	static final String DISPUTE = "DISPUTE";

	private final EvidenceImageStore images;

	private final ImageStorage storage;

	private final ImageTranscoder transcoder;

	private final ModerationParameters parameters;

	private final Clock clock;

	EvidenceImageService(EvidenceImageStore images, ImageStorage storage, ImageTranscoder transcoder,
			ModerationParameters parameters, Clock clock) {
		this.images = images;
		this.storage = storage;
		this.transcoder = transcoder;
		this.parameters = parameters;
		this.clock = clock;
	}

	/**
	 * @param uploadMethod always PUT, with {@code contentType} as the Content-Type header
	 */
	public record UploadTicket(UUID imageId, String uploadUrl, String uploadMethod, String contentType,
			Instant expiresAt, long maxSizeBytes) {

	}

	/**
	 * @param status UPLOADING, READY or REJECTED
	 * @param url a short-lived link to the cleaned photo, once READY
	 */
	public record EvidenceImageView(UUID imageId, String status, @Nullable String rejectReason, @Nullable String url) {

	}

	/**
	 * @throws InvalidRequestException {@code INVALID_IMAGE} for a type other than JPEG,
	 * PNG or WebP, or a declared size over {@code image.max_bytes}
	 */
	public UploadTicket requestUpload(UUID ownerId, @Nullable String contentType, long sizeBytes) {
		ImageUploadPolicy policy = parameters.imageUploadPolicy();
		String standardType = policy.validate(contentType, sizeBytes);
		UUID imageId = UUID.randomUUID();
		String originalKey = StorageKeyPrefixes.EVIDENCE_INCOMING + ownerId + "/" + imageId + "."
				+ policy.fileExtensionOf(standardType);
		images.insertUploading(imageId, ownerId, originalKey, clock.instant());
		PresignedUrl upload = storage.presignUpload(originalKey, standardType);
		return new UploadTicket(imageId, upload.url(), upload.method(), standardType, upload.expiresAt(),
				policy.maxSizeBytes());
	}

	/**
	 * Upload-complete: cleans the photo now. Calling it again returns the status.
	 * @throws InvalidRequestException {@code INVALID_IMAGE} when nothing was uploaded or
	 * the photo cannot be used; the image is marked REJECTED, so this does not roll back
	 * @throws ResourceNotFoundException {@code IMAGE_NOT_FOUND} unless the caller owns it
	 */
	@Transactional(noRollbackFor = InvalidRequestException.class)
	public EvidenceImageView completeUpload(UUID ownerId, UUID imageId) {
		EvidenceImageRow image = owned(ownerId, imageId);
		if (image.isProcessed()) {
			return viewOf(image);
		}
		try {
			byte[] original = storage.read(image.originalKey())
				.orElseThrow(() -> new UnusableImageException(ImageRejectReason.DECODE_ERROR,
						"Nothing was uploaded for this image."));
			TranscodedImage cleaned = transcoder.transcode(original, verifiedFormat(original, image));
			String objectKey = StorageKeyPrefixes.EVIDENCE_IMAGES + imageId + ".webp";
			storage.store(objectKey, cleaned.large(), WEBP_CONTENT_TYPE);
			images.markReady(imageId, objectKey, clock.instant());
		}
		catch (UnusableImageException ex) {
			log.info("Evidence image {} rejected: {}", imageId, ex.reason());
			images.markRejected(imageId, ex.reason().name(), clock.instant());
			throw new InvalidRequestException(ErrorCodes.INVALID_IMAGE, ex.getMessage(),
					Map.of("rejectReason", ex.reason().name()));
		}
		finally {
			storage.delete(image.originalKey());
		}
		return viewOf(images.findById(imageId).orElseThrow());
	}

	@Transactional(readOnly = true)
	public EvidenceImageView view(UUID ownerId, UUID imageId) {
		return viewOf(owned(ownerId, imageId));
	}

	/**
	 * The keys of up to {@code max} of the owner's READY, unused photos, in the given
	 * order. {@link #markAttached} then ties them to the report or dispute.
	 * @throws InvalidRequestException {@code VALIDATION_FAILED} on {@code field} for too
	 * many or repeated ids
	 * @throws UnprocessableRequestException {@code IMAGE_INVALID} when one is not the
	 * owner's READY, unused photo
	 */
	List<String> usableKeys(UUID ownerId, List<UUID> imageIds, int max, String field) {
		if (imageIds.size() > max || new LinkedHashSet<>(imageIds).size() != imageIds.size()) {
			throw InvalidRequestException.invalidField(field, "at most " + max + " different images");
		}
		Map<UUID, EvidenceImageRow> found = images.findAllById(imageIds)
			.stream()
			.collect(Collectors.toMap(EvidenceImageRow::id, Function.identity()));
		return imageIds.stream().map(id -> {
			EvidenceImageRow image = found.get(id);
			if (image == null || !image.ownerId().equals(ownerId) || !image.isReady() || image.isAttached()) {
				throw new UnprocessableRequestException(ErrorCodes.IMAGE_INVALID,
						"Image " + id + " is not a ready, unused evidence photo of yours.");
			}
			return Objects.requireNonNull(image.objectKey());
		}).toList();
	}

	/**
	 * @param targetType {@value #REPORT} or {@value #DISPUTE}
	 */
	void markAttached(List<UUID> imageIds, String targetType, UUID targetId) {
		images.attach(imageIds, targetType, targetId);
	}

	/**
	 * A short-lived link to a cleaned photo, for moderators and the uploader.
	 */
	String linkOf(String objectKey) {
		return storage.presignDownload(objectKey).url();
	}

	private EvidenceImageRow owned(UUID ownerId, UUID imageId) {
		return images.findById(imageId)
			.filter(image -> image.ownerId().equals(ownerId))
			.orElseThrow(() -> new ResourceNotFoundException(ErrorCodes.IMAGE_NOT_FOUND, "Image not found."));
	}

	private EvidenceImageView viewOf(EvidenceImageRow image) {
		String key = image.objectKey();
		return new EvidenceImageView(image.id(), image.status(), image.rejectReason(),
				key == null ? null : linkOf(key));
	}

	private ImageFormat verifiedFormat(byte[] original, EvidenceImageRow image) {
		if (original.length > parameters.imageUploadPolicy().maxSizeBytes()) {
			throw new UnusableImageException(ImageRejectReason.TOO_LARGE, "The image is larger than allowed.");
		}
		ImageFormat format = ImageFormat.detect(original)
			.orElseThrow(() -> new UnusableImageException(ImageRejectReason.TYPE_MISMATCH,
					"The content is not a JPEG, PNG or WebP image."));
		String declaredType = storage.find(image.originalKey()).map(StoredObject::contentType).orElse(null);
		if (!format.mimeType().equals(declaredType)) {
			throw new UnusableImageException(ImageRejectReason.TYPE_MISMATCH,
					"The content is " + format.mimeType() + ", not " + declaredType + ".");
		}
		if (!format.isDecodable()) {
			throw new UnusableImageException(ImageRejectReason.UNSUPPORTED_TYPE,
					format.mimeType() + " is not supported; upload a JPEG.");
		}
		return format;
	}

}
