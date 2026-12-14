package vn.edu.uit.nearby.nearby_backend.payment.domain.account;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import vn.edu.uit.nearby.nearby_backend.shared.constant.ErrorCodes;
import vn.edu.uit.nearby.nearby_backend.shared.error.InvalidRequestException;

/**
 * The NAPAS bank list the seller picks from on A24 (FR-PM-02 "ngân hàng trong danh sách
 * NAPAS").
 */
public final class Banks {

	private final Map<String, Bank> byBin;

	public Banks(List<Bank> banks) {
		if (banks.isEmpty()) {
			throw new IllegalArgumentException("The bank list is empty");
		}
		this.byBin = banks.stream()
			.collect(Collectors.toMap(Bank::bin, Function.identity(), (first, second) -> first, LinkedHashMap::new));
	}

	public List<Bank> all() {
		return List.copyOf(byBin.values());
	}

	/**
	 * @throws InvalidRequestException {@code INVALID_BANK} for a BIN not in the list
	 */
	public Bank require(String bin) {
		Bank bank = byBin.get(bin);
		if (bank == null) {
			throw new InvalidRequestException(ErrorCodes.INVALID_BANK, "Pick a bank from the list.",
					Map.of("bankBin", bin));
		}
		return bank;
	}

}
