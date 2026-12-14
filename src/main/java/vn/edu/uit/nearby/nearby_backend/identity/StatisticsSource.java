package vn.edu.uit.nearby.nearby_backend.identity;

import java.util.List;

/**
 * SPI of the W02 statistics (FR-AD-04, UC-AD-15, register AD-W1): each module counts its
 * own tables and identity composes the dashboard. A metric no source reports is 0 ("Không
 * có dữ liệu: giá trị 0"). Implementations read only their module's tables and may leave
 * out zero values.
 */
public interface StatisticsSource {

	List<StatisticValue> collect(StatisticsWindow window);

}
