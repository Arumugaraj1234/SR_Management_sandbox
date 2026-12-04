package com.vmfg.sales.request;

import lombok.Getter;
import lombok.Setter;

// Remove the uploaded budget sheet of an enquiry while it is still Open (before BS Verified)
@Getter
@Setter
public class RemoveBudgetSheetRequest {

	private String masterId;
	private String tenantId;
	private String empId;
	private String remarks;

}
