package vn.edu.uit.nearby.nearby_backend.reputation.infrastructure;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import vn.edu.uit.nearby.nearby_backend.reputation.domain.ReviewTag;

public interface ReviewTagRepository extends JpaRepository<ReviewTag, Short> {

	List<ReviewTag> findByCodeIn(Collection<String> codes);

	List<ReviewTag> findByActiveTrueOrderBySortOrder();

}
