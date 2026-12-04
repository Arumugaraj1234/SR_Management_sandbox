package com.vmfg.finance.services.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.vmfg.design.dao.impl.IndentUploadDAO;
import com.vmfg.design.dao.interfaces.IIndentUploadDAO;
import com.vmfg.finance.dao.interfaces.IPraDAO;
import com.vmfg.finance.entity.GetPraDtlEntity;
import com.vmfg.finance.entity.GrnDtlsEntity;
import com.vmfg.finance.entity.PraDtlListEntity;
import com.vmfg.finance.entity.PraDtlsHistoryEntity;
import com.vmfg.finance.entity.PraStatusEntity;
import com.vmfg.finance.request.PraCancelRequest;
import com.vmfg.finance.request.PraInsertRequest;
import com.vmfg.finance.request.RetrievePraRequest;
import com.vmfg.finance.request.UdpatePraHdrSeqRequest;
import com.vmfg.finance.request.getPraDtlRequest;
import com.vmfg.scm.request.GetGrnHdrRequest;
import com.vmfg.finance.services.interfaces.IPraService;
import com.vmfg.general.dao.impl.StageManagementDAO;
import com.vmfg.general.entity.DocumentStatusMstEntity;
import com.vmfg.general.response.ResponseAsList;
import com.vmfg.general.response.ResponseAsMessage;
import com.vmfg.general.response.ResponseMessageMap;
import com.vmfg.sales.dao.impl.EnquiryDAO;
import com.vmfg.sales.dao.impl.UploadManagementDAO;
import com.vmfg.scm.dao.impl.IndentGroupDAO;
import com.vmfg.scm.dao.impl.PoDAO;
import com.vmfg.scm.entity.PoPaymentTermEntity;
import com.vmfg.task.dao.impl.DesignTaskDAO;
import com.vmfg.task.dao.interfaces.IDesignTaskDAO;
import com.vmfg.util.CommonMethod;
import com.vmfg.util.CommonNotifyMethod;

@Service
public class PraService implements IPraService {
	private static final Logger logger = LoggerFactory.getLogger(PraService.class);
	@Autowired
	IPraDAO iPraDAO;
	
	@Autowired
	PoDAO poDao;

	@Autowired
	private UploadManagementDAO uploadManagementDAO;

	@Autowired
	DesignTaskDAO designTaskDAO;
	
	@Autowired
	StageManagementDAO stageManagementDAO;
	
	@Autowired
	IDesignTaskDAO iDesignTaskDAO;
	
	@Autowired
	IndentUploadDAO indentUploadDAO;
	
	@Autowired
	EnquiryDAO enquiryDao;
	
	@Autowired
	CommonNotifyMethod commonNotifyMethod;
	
	@Autowired
	private IIndentUploadDAO iIndentUploadDAO;
	
	@Autowired
	private IndentGroupDAO indentGroupDAO;

	// Null/blank-safe BigDecimal parse — several of these fields (transport/pf/insurance/other
	// charges, tds/retention/ld/others) are optional in the UI and can arrive as null or "",
	// which the UI itself already treats as 0 (see PRASearchCard's getFormattedValue).
	private static BigDecimal parseAmount(Object value) {
		if (value == null) {
			return BigDecimal.ZERO;
		}
		String str = String.valueOf(value).trim();
		if (str.isEmpty() || str.equalsIgnoreCase("null")) {
			return BigDecimal.ZERO;
		}
		try {
			return new BigDecimal(str);
		} catch (NumberFormatException ex) {
			return BigDecimal.ZERO;
		}
	}

	// One lock per payment term so two PRA submits on the same term can't both pass the claimable check.
	private static final java.util.concurrent.ConcurrentHashMap<String, Object> POT_LOCKS = new java.util.concurrent.ConcurrentHashMap<>();

	@Override
	public ResponseAsMessage insertPRA(PraInsertRequest praInsertRequest) {
		boolean isNewPra = praInsertRequest.getPraId() == null || praInsertRequest.getPraId().equalsIgnoreCase("");
		String potId = praInsertRequest.getPotId();
		if (!isNewPra || potId == null || potId.trim().isEmpty()) {
			return insertPRAImpl(praInsertRequest);
		}
		synchronized (POT_LOCKS.computeIfAbsent(potId.trim(), k -> new Object())) {
			// Server-side re-check of the PO screen's PRA-button rule on fresh DB data: blocks a second PRA
			// on a term that is already fully claimed (stale popup/tab or near-simultaneous submit), which
			// left terms with negative pending (e.g. BGRN/2026/1096/680 PRA5353 + PRA5354, 2026-11-05).
			if (!isPotClaimable(potId.trim())) {
				ResponseAsMessage blocked = new ResponseAsMessage();
				blocked.setResponseCode(ResponseMessageMap.failToupdateCode);
				blocked.setResponseMessage("A PRA has already been raised for the full value of this payment term. Please refresh the PO to see the latest PRAs.");
				logger.error("insertPRA blocked: POT_ID " + potId + " already fully claimed");
				return blocked;
			}
			return insertPRAImpl(praInsertRequest);
		}
	}

	// Mirrors showPraButton in Polocal/Poimport/Poservice: claimable while the term's pending is >= 1 (after
	// rounding), or - on the last term - while PO GST/IGST, transport, P&F, insurance or other charges are
	// still unclaimed (GST-only PRA on a fully paid last term stays allowed). Fails open if the lookup errors.
	private boolean isPotClaimable(String potId) {
		Map<String, Object> info = iPraDAO.getPotClaimableInfo(potId);
		if (info == null) {
			return true;
		}
		BigDecimal half = new BigDecimal("0.5");
		if (parseAmount(info.get("PENDING_AMOUNT")).compareTo(half) >= 0) {
			return true;
		}
		if ("1".equals(String.valueOf(info.get("IS_LAST")))) {
			String[] cols = { "PEND_GST", "PEND_TRANSPORT", "PEND_PF", "PEND_INSURANCE", "PEND_OTHER" };
			for (String c : cols) {
				if (parseAmount(info.get(c)).compareTo(half) >= 0) {
					return true;
				}
			}
		}
		return false;
	}

	private ResponseAsMessage insertPRAImpl(PraInsertRequest praInsertRequest) {
		ResponseAsMessage returnList = new ResponseAsMessage();
		String seq = "1";

		try {
			if(praInsertRequest.getPraId() != null && !praInsertRequest.getPraId().equalsIgnoreCase("")) {
				//update
				// Recompute amountPayable server-side from this PRA's own immutable INVOICE_VALUE/GST_VALUE/IGST_VALUE
				// (fetched fresh from DB) plus the freshly-submitted charges/TDS/retention/LD/others, instead of
				// trusting the client-computed total — closes the gap that let a stale/wrong client value
				// (e.g. from rapid back-to-back approvals) get persisted verbatim. See project_pra_race_condition_fixes memory.
				String recomputedAmountPayable = praInsertRequest.getAmountPayable();
				Map<String, Object> invoiceGst = iPraDAO.getInvoiceGstByPraId(praInsertRequest.getPraId(), praInsertRequest.getTenantId());
				if (invoiceGst != null) {
					BigDecimal invoice = parseAmount(invoiceGst.get("INVOICE_VALUE"));
					BigDecimal gstVal = parseAmount(invoiceGst.get("GST_VALUE"));
					BigDecimal igstVal = parseAmount(invoiceGst.get("IGST_VALUE"));
					BigDecimal transport = parseAmount(praInsertRequest.getTransportValue());
					BigDecimal pf = parseAmount(praInsertRequest.getPfValue());
					BigDecimal insurance = parseAmount(praInsertRequest.getInsuranceValue());
					BigDecimal otherCharge = parseAmount(praInsertRequest.getOtherValue());
					BigDecimal tds = parseAmount(praInsertRequest.getTds());
					BigDecimal retention = parseAmount(praInsertRequest.getRetention());
					BigDecimal ld = parseAmount(praInsertRequest.getLd());
					BigDecimal othersDeduction = parseAmount(praInsertRequest.getOthers());

					BigDecimal gross = invoice.add(gstVal).add(igstVal).add(transport).add(pf).add(insurance).add(otherCharge);
					BigDecimal tdsDeduction = tds.divide(new BigDecimal("100")).multiply(gross);
					BigDecimal recomputed = gross.subtract(tdsDeduction).subtract(retention).subtract(ld).subtract(othersDeduction);
					if (recomputed.compareTo(BigDecimal.ZERO) < 0) {
						recomputed = BigDecimal.ZERO;
					}
					recomputedAmountPayable = recomputed.setScale(2, RoundingMode.HALF_UP).toPlainString();
				} else {
					logger.error("PRA update: could not fetch INVOICE_VALUE/GST_VALUE/IGST_VALUE for praId=" + praInsertRequest.getPraId() + "; falling back to client-submitted amountPayable");
				}
				int updatePraHdr = iPraDAO.updatePraHdr(praInsertRequest.getInvoiceNumber(), praInsertRequest.getInvoiceDate(),praInsertRequest.getTransportValue(),praInsertRequest.getPfValue(),praInsertRequest.getInsuranceValue(),praInsertRequest.getOtherValue(),praInsertRequest.getRemarks(),praInsertRequest.getTds(),recomputedAmountPayable,praInsertRequest.getRetention(),praInsertRequest.getLd(),praInsertRequest.getOthers(), praInsertRequest.getPraId());
				List<String> indentDtlIds = iPraDAO.getIndentDtlId(praInsertRequest.getPraId(), praInsertRequest.getTenantId());
				String UpdatedDateTime = "";
				String type = "PRA";
				String colName = "PRA_COMPLETED_DATETIME";
				for (String indentDtl : indentDtlIds) {
					if (indentDtl != null && !indentDtl.equalsIgnoreCase("")) {
						String count = iPraDAO.getCountAsCompleted(indentDtl, praInsertRequest.getTenantId());
						if (count.equalsIgnoreCase("0")) {
							UpdatedDateTime = indentGroupDAO.getLastUpdatedDateTime(indentDtl, praInsertRequest.getTenantId(), type);
							if (!UpdatedDateTime.equalsIgnoreCase("") && !UpdatedDateTime.equalsIgnoreCase(null)) {
								indentGroupDAO.updateLastUpdatedDateTime(indentDtl, colName, UpdatedDateTime, praInsertRequest.getTenantId());
							} else {
								indentGroupDAO.reUpdatedDateTimeIndentDtl(indentDtl, colName, praInsertRequest.getTenantId());
							}
						}
					}
				} 
				  if(updatePraHdr>0) {
//					  iPraDAO.insertPraStatusDtl(praInsertRequest.getPraId(), seq, praInsertRequest.getStatusCode(), praInsertRequest.getTenantId(), praInsertRequest.getRemarks(), praInsertRequest.getEmpId());
					  returnList.setResponseCode(ResponseMessageMap.responseCodeOk);
					  returnList.setResponseMessage(ResponseMessageMap.successUpdated);
				  }else {
					  returnList.setResponseCode(ResponseMessageMap.failToupdateCode);
						returnList.setResponseMessage(ResponseMessageMap.failToupdateMsg);
				  }
				
			}else {
				//insert
				if (praInsertRequest.getTenantId() == null || praInsertRequest.getTenantId().trim().isEmpty()) {
					returnList.setResponseCode(ResponseMessageMap.responseCodeNotOk);
					returnList.setResponseMessage("Session expired or invalid. Please log out and log back in, then try again.");
					return returnList;
				}
				int praHdrId =0;
				String lastPraCode = iPraDAO.getLastPraCode();
				String praCode = CommonMethod.genNewPraCode(lastPraCode);
			
				List<PoPaymentTermEntity> paymentTerm =	poDao.getPoPaymentTermListByPotId(praInsertRequest.getPotId());
				if(paymentTerm.size()>0) {
					List<DocumentStatusMstEntity> liststageManagement=		enquiryDao.getfirstSeqByDocType("DC077", praInsertRequest.getTenantId());
			//		List<ProcessConfigEntity> liststageManagement =		stageManagementDAO.getprocessDtlcurrentSeq(praInsertRequest.getPmId(), "1", praInsertRequest.getTenantId());
				if(liststageManagement.size()>0) {
					praInsertRequest.setStatus(liststageManagement.get(0).getCurrSequence() );
					praInsertRequest.setStatusCode(liststageManagement.get(0).getDocStatus());
					//BigDecimal invoiceVal = new BigDecimal(paymentTerm.get(0).getPercentage()).multiply(new BigDecimal(praInsertRequest.getOrderValue())).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);	
				//praInsertRequest.setInvoiceValue(invoiceVal.toString());
					praInsertRequest.setPercentage(paymentTerm.get(0).getPercentage());
				praInsertRequest.setPaymentTerms(paymentTerm.get(0).getTerm());

				BigDecimal gst = new BigDecimal(praInsertRequest.getGst());
				BigDecimal iGst = new BigDecimal(praInsertRequest.getIgst());
				BigDecimal pf = new BigDecimal(praInsertRequest.getPfValue());
				BigDecimal transport = new BigDecimal(praInsertRequest.getTransportValue());
				BigDecimal insurance = new BigDecimal(praInsertRequest.getInsuranceValue());
				BigDecimal other = new BigDecimal(praInsertRequest.getOtherValue());
				BigDecimal invoice = new BigDecimal(praInsertRequest.getInvoiceValue());
				BigDecimal total = gst.add(pf).add(transport).add(insurance).add(other).add(invoice).add(iGst);
				String amountPayable= total.toPlainString();
				praInsertRequest.setAmountPayable(amountPayable);

				 praHdrId = iPraDAO.InsertPraHdr(praInsertRequest,praCode , praInsertRequest.getIsLast());
				 List<String> messageList = new ArrayList<>();
				 messageList.add(praCode);
				 
				 String nextApprDesig = iIndentUploadDAO.getIndentNxtAppDesc("DC077", "1", "default",praInsertRequest.getTenantId());
				 int mstId =iPraDAO.getMstId(praInsertRequest.getPmHdrId());
				 int projectCode =iPraDAO.getProjId(praInsertRequest.getPmHdrId());
				 messageList.add(String.valueOf(projectCode));
				 messageList.add(praInsertRequest.getEmpId());
				 messageList.add(praInsertRequest.getPoCode());

//					Add PRA status entry after 'PRA' created
					iPraDAO.insertPraStatusDtl(String.valueOf(praHdrId), seq, praInsertRequest.getStatusCode(), praInsertRequest.getTenantId(), "Created", praInsertRequest.getEmpId());
				commonNotifyMethod.InvokeNotificationMethod(1, 55, null,praInsertRequest.getTenantId() , messageList,new ArrayList<>() , "1", praInsertRequest.getProcessCode(), String.valueOf(mstId), nextApprDesig);
				commonNotifyMethod.InvokeApprovalDesigMethod(praInsertRequest.getProcessCode(),
						"DC077",  String.valueOf(praHdrId) , praInsertRequest.getPmHdrId(), praInsertRequest.getTenantId(),
						"", nextApprDesig ,praInsertRequest.getEnquiryId(),praCode);


				if(praInsertRequest.getGrnHdrId() != null && !praInsertRequest.getGrnHdrId().equalsIgnoreCase("")) {
				String grnDtlIds =iPraDAO.grnDtlList(praInsertRequest.getGrnHdrId(),praInsertRequest.getTenantId());
					if(grnDtlIds != null) {
						String[] dtlArr = grnDtlIds.split(",");
			        	for(int i=0;i<dtlArr.length;i++) {
				      	int PraDtl = iPraDAO.InsertPraDtl(dtlArr[i],praHdrId);
				      	String dtlId = String.valueOf(PraDtl);
				      	String praId = String.valueOf(praHdrId);
				        String indentDtl = iPraDAO.getDtlId(praId, dtlId);
					    String UpdatedDateTime = "";
					    String type = "PRA_REQUEST";
					    String colName = "PRA_REQUESTED_DATETIME";
					          if(!indentDtl.equalsIgnoreCase("") && indentDtl != null ) {
						      UpdatedDateTime = indentGroupDAO.getLastUpdatedDateTime(indentDtl, praInsertRequest.getTenantId(), type);
						            if(!UpdatedDateTime.equalsIgnoreCase("") && !UpdatedDateTime.equalsIgnoreCase(null)) {
							        indentGroupDAO.updateLastUpdatedDateTime(indentDtl, colName, UpdatedDateTime, praInsertRequest.getTenantId());
						            }else {
						            	indentGroupDAO.updateLastUpdatedDateTime(indentDtl, colName, CommonMethod.getCurrentDateTime(), praInsertRequest.getTenantId());
						            }
					          }
				        }
					}
				}
				}
			}
				if(praHdrId>0) {
					String paymentPending = iPraDAO.getPotPendingAmnt(praInsertRequest.getPotId());
					BigDecimal pending = new BigDecimal(paymentPending);
					// Deduct the full GST-inclusive payable, not just the base invoice value. For a non-last
					// term the frontend always sends GST/transport/PF/insurance/other as 0, so amountPayable
					// equals invoiceValue there anyway (no behavior change); on a term's last PRA-eligible
					// term (single 100% term, or the final installment of a multi-term PO) those charges can
					// be non-zero, and subtracting only invoiceValue used to leave a permanent GST-sized
					// phantom balance in PENDING_AMOUNT that let further PRAs be created past what was owed.
					BigDecimal payableAmnt = new BigDecimal(praInsertRequest.getAmountPayable());
					pending = pending.subtract(payableAmnt);

					String pendAmt = pending.toString();

					iPraDAO.updatePotPendingAmnt(praInsertRequest.getPotId(),pendAmt);

					if(praInsertRequest.getIsLast().equalsIgnoreCase("1")){
					String paymentPendingAfterUpdt = iPraDAO.getPotPendingAmnt(praInsertRequest.getPotId());
						BigDecimal pendingAftrUpdt = new BigDecimal(paymentPendingAfterUpdt);
						if (pendingAftrUpdt.compareTo(BigDecimal.ZERO) > 0) {
							iPraDAO.updatePotPendingAmnt(praInsertRequest.getPotId(), BigDecimal.ZERO.toString());
							// |---> GST value in the pending amount will be removed as GST is handled separately in the PRA...
						}
					}


				}


				if(praHdrId>0) {
					returnList.setResponseCode(ResponseMessageMap.responseCodeOk);
				returnList.setResponseMessage(ResponseMessageMap.successInserted);
				}else {
					  returnList.setResponseCode(ResponseMessageMap.failToupdateCode);
						returnList.setResponseMessage(ResponseMessageMap.failToCreateMsg);
				}
			}
			
		} catch (Exception ex) {
			logger.error("PraService Service Method Error " + ex);
			returnList.setResponseCode(ResponseMessageMap.failToupdateCode);
			returnList.setResponseMessage("PRA creation failed: " + ex.getMessage());

		}
		return returnList;
	}

	@Override
	public ResponseAsMessage praCancel(PraCancelRequest praCancelRequest){
		ResponseAsMessage returnList = new ResponseAsMessage();
		String tenantid = praCancelRequest.getTenantId();

		try{
			String praId = praCancelRequest.getPraId();
			String desiCode = iDesignTaskDAO.getEmpDesinationCode(praCancelRequest.getEmpId(), tenantid);
			if (!isPraCancelAllowed(praId, isPraCancelDesignation(desiCode, tenantid))) {
				returnList.setResponseMessage("You are not allowed to cancel this PRA, or it has already moved past SCM. Please refresh and try again.");
				returnList.setResponseCode(ResponseMessageMap.failToupdateCode);
				return returnList;
			}
//			List<String> praIds = iPraDAO.getPraIdsByPoId(praCancelRequest.getPoId(), tenantid);
//			for(String praId : praIds){
			iPraDAO.praCancel(praId, tenantid, praCancelRequest.getEmpId());
//			}
			returnList.setResponseMessage("PRA cancellation completed successfully.");
			returnList.setResponseCode("200");
		} catch (Exception e) {
			returnList.setResponseMessage("PRA cancellation failed: " + e.getMessage());
			returnList.setResponseCode("500");
			throw new RuntimeException(e);
		}
		return returnList;
	}

	// PRA Cancel is only for designations on the DC077 "PRA Cancel" row (CURR_SEQUENCE 3, DS168),
	// and only while the PRA is still with SCM (Created / Purchase approved), live and not completed
	private boolean isPraCancelDesignation(String desiCode, String tenantId) {
		return indentUploadDAO.getApprovebtnEnableByCurr(desiCode, tenantId, "DC077", "3") > 0;
	}

	// PRA PDF download: only once the PRA reaches PM Approved (DC077 seq 4) or a later stage
	// (Finance Approved 5, legacy Director 8, Tally Closed 9 / Partially Paid 10), or is completed
	// (old PRAs closed at Purchase approved before the PM stage existed). Cancelled PRAs never.
	public static boolean isPraDownloadAllowed(String status, String isCompleted, String isLatest) {
		if ("0".equals(isLatest)) {
			return false;
		}
		if ("1".equals(isCompleted)) {
			return true;
		}
		try {
			return status != null && Integer.parseInt(status.trim()) >= 4;
		} catch (NumberFormatException e) {
			return false;
		}
	}

	// Per-status lifecycle lookups used by the PRA list (retrievePRA). Same queries and the same
	// order as the old per-row code; only the result is reused for every PRA with that status.
	private static class PraStageInfo {
		List<DocumentStatusMstEntity> currSeqDocLifeCycleMstList;
		List<DocumentStatusMstEntity> docLifeCycleMstList;
		int approveBtnEnable;
		int approveNextBtnEnable;
	}

	private PraStageInfo loadPraStageInfo(String status, String rowTenantId, String desiCode,
			RetrievePraRequest retrievePraReq) {
		PraStageInfo info = new PraStageInfo();
		info.currSeqDocLifeCycleMstList = stageManagementDAO.getDocDtlcurrentSeq(retrievePraReq.getDocTypeCode(), status, rowTenantId);
		info.docLifeCycleMstList = iDesignTaskDAO.getNextSeqandStatus(
				Integer.parseInt(status),
				retrievePraReq.getDocTypeCode(), retrievePraReq.getTenantId());
		List<DocumentStatusMstEntity> currSeqDocLifeCycleMstList = info.currSeqDocLifeCycleMstList;
		List<DocumentStatusMstEntity> docLifeCycleMstList = info.docLifeCycleMstList;
		if (docLifeCycleMstList.size() > 0) {
			info.approveBtnEnable = indentUploadDAO.getApprovebtnEnableByCurr(desiCode, rowTenantId,
					retrievePraReq.getDocTypeCode(),
					currSeqDocLifeCycleMstList.get(0).getCurrSequence());
			info.approveNextBtnEnable = indentUploadDAO.getApprovebtnEnableByCurr(desiCode, rowTenantId,
					retrievePraReq.getDocTypeCode(),
					docLifeCycleMstList.get(0).getCurrSequence());
			String nextStatusCode = indentUploadDAO.getStatusCodebySeqAndDocType(
					docLifeCycleMstList.get(0).getCurrSequence(), rowTenantId, retrievePraReq.getDocTypeCode());
			docLifeCycleMstList.get(0).setNextSeqStatusCode(nextStatusCode);
			docLifeCycleMstList.get(0).setNextSeqStatusDesc(iDesignTaskDAO.getStatusByDesc(nextStatusCode, rowTenantId));
			// cancel seq
			if (currSeqDocLifeCycleMstList.get(0).getCancelSeq() != null) {
				docLifeCycleMstList.get(0).setCancelSeq(currSeqDocLifeCycleMstList.get(0).getCancelSeq());
				String cancelStatusCode = indentUploadDAO.getStatusCodebySeqAndDocType(
						currSeqDocLifeCycleMstList.get(0).getCancelSeq(), rowTenantId, retrievePraReq.getDocTypeCode());
				docLifeCycleMstList.get(0).setCancelStatusCode(cancelStatusCode);
				docLifeCycleMstList.get(0).setCancelStatusDesc(iDesignTaskDAO.getStatusByDesc(cancelStatusCode, rowTenantId));
			} else {
				docLifeCycleMstList.get(0).setCancelSeq(null);
			}
		}
		return info;
	}

	// Same rule as isPraCancelAllowed(praId, ...) but from the already-loaded pra_hdr row values
	private boolean isPraCancelAllowed(String status, String isCompleted, String isLatest, boolean cancelDesignation) {
		if (!cancelDesignation) {
			return false;
		}
		return ("1".equals(status) || "2".equals(status))
				&& !"1".equals(isCompleted)
				&& !"0".equals(isLatest);
	}

	private boolean isPraCancelAllowed(String praId, boolean cancelDesignation) {
		if (!cancelDesignation) {
			return false;
		}
		Map<String, Object> praStatus = iPraDAO.getPraCurrentStatus(praId);
		if (praStatus == null) {
			return false;
		}
		String status = String.valueOf(praStatus.get("STATUS"));
		return ("1".equals(status) || "2".equals(status))
				&& !"1".equals(String.valueOf(praStatus.get("IS_COMPLETED")))
				&& !"0".equals(String.valueOf(praStatus.get("IS_LATEST")));
	}

	@Override
	public ResponseAsList getPraDtl(getPraDtlRequest getPraDtlReq) {
			ResponseAsList returnL = new ResponseAsList();
		try {
			List<GetPraDtlEntity> returnList = null;
			List<DocumentStatusMstEntity> docLifeCycleMstList = new ArrayList<>();
			List<DocumentStatusMstEntity> currSeqDocLifeCycleMstList = new ArrayList<>();

			int approveBtnEnable = 0;
			String docGroup = "default";
			String employeeId = getPraDtlReq.getEmpId();
			
			returnList = iPraDAO.getPraDtlList(getPraDtlReq.getPraId(),getPraDtlReq.getTenantId());

				for(int i =0;i<returnList.size();i++) {
				List<PraDtlListEntity> praDtl = iPraDAO.getpraSubList(returnList.get(i).getPraId(), returnList.get(i).getTenantId());
				List<GrnDtlsEntity>grnlist=iPraDAO.getgrnlist(returnList.get(i).getGrnHdrId(),returnList.get(i).getTenantId());
				List<PraDtlsHistoryEntity> praList=iPraDAO.getprahistory(getPraDtlReq.getPraId(),getPraDtlReq.getTenantId());
				List<PraStatusEntity> praStatusEntities = iPraDAO.getPraStatusList(returnList.get(i).getPraId());

				//Retrieval of Po Cost Type Description in the PRA detail view
				String pocostTypeDesc = iPraDAO.getPoCostTypeDesc(getPraDtlReq.getPraId(), getPraDtlReq.getTenantId());
				returnList.get(i).setPoCostType(pocostTypeDesc);

				returnList.get(i).setPraStatusList(praStatusEntities);
				returnList.get(i).setGetPraDtl(praList);
				returnList.get(i).setGrnDtl(grnlist);
				returnList.get(i).setDtl(praDtl);

				//Document Life cycle Mst logic
					String currSeq=returnList.get(i).getStatus();
//					mainList.get(i).setSeqStatusDesc(designTaskDAO.getStatusByDesc(mainList.get(i).getSeqStatus(), idAndTenantIdReq.getTenantId()));

					currSeqDocLifeCycleMstList = stageManagementDAO.getDocDtlcurrentSeqByDocGrp("DC077", currSeq,
							getPraDtlReq.getTenantId(), docGroup);
					docLifeCycleMstList = designTaskDAO.getNextSeqandStatusByDoc(Integer.parseInt(currSeq), "DC077",
							getPraDtlReq.getTenantId(), docGroup);
					if(docLifeCycleMstList != null && docLifeCycleMstList.size()>0) {

						String designCode = uploadManagementDAO.getDesigCodeByEmpId(employeeId,
								getPraDtlReq.getTenantId());

						approveBtnEnable = indentUploadDAO.getApprovebtnEnable(designCode, docGroup ,
								getPraDtlReq.getTenantId(), "DC077", docLifeCycleMstList.get(0).getCurrSequence());

						if (approveBtnEnable == 1) {
							// curr seq
							docLifeCycleMstList.get(0).setDocTypeDesc(indentUploadDAO.getDocTypeDescByDocType(
									docLifeCycleMstList.get(0).getDocType(), getPraDtlReq.getTenantId()));
							docLifeCycleMstList.get(0)
									.setDocStatusDesc(designTaskDAO.getStatusByDesc(
											indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
													docLifeCycleMstList.get(0).getCurrSequence(),
													getPraDtlReq.getTenantId(), "DC077", docGroup),
											getPraDtlReq.getTenantId()));// Current seq docStatus

							// Previous Seq
							docLifeCycleMstList.get(0).setPreviousSeq(currSeq);
							docLifeCycleMstList.get(0)
									.setPreviousSeqStatusCode(indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(currSeq,
												getPraDtlReq.getTenantId(), "DC077", docGroup));

							docLifeCycleMstList.get(0)
									.setPreviousSeqStatusDesc(designTaskDAO.getStatusByDesc(
											indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(currSeq,
													getPraDtlReq.getTenantId(), "DC077", docGroup),
											getPraDtlReq.getTenantId()));

							// cancel seq
							if (currSeqDocLifeCycleMstList.get(0).getCancelSeq() != null) {
								docLifeCycleMstList.get(0).setCancelSeq(currSeqDocLifeCycleMstList.get(0).getCancelSeq());
								docLifeCycleMstList.get(0)
										.setCancelStatusCode(indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
												currSeqDocLifeCycleMstList.get(0).getCancelSeq(),
												getPraDtlReq.getTenantId(), "DC077", docGroup));

								docLifeCycleMstList.get(0)
										.setCancelStatusDesc(designTaskDAO.getStatusByDesc(
												indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
														currSeqDocLifeCycleMstList.get(0).getCancelSeq(),
														getPraDtlReq.getTenantId(), "DC077", docGroup),
												getPraDtlReq.getTenantId()));

							}else {
								docLifeCycleMstList.get(0).setCancelSeq(null);
							}

							returnList.get(i).setDocStatusMst(docLifeCycleMstList);
							returnList.get(i).setIsEditable(docLifeCycleMstList.get(0).getIsEditable()!=null && docLifeCycleMstList.get(0).getIsEditable()!=""? docLifeCycleMstList.get(0).getIsEditable():"0");
						}else {
							returnList.get(i).setIsEditable("0");
						}

					}else {
						returnList.get(i).setIsEditable("0");
					}
				}
			if (returnList.size() > 0) {
				returnL.setResponseCode(ResponseMessageMap.responseCodeOk);
				returnL.setResponseMessage(ResponseMessageMap.success);
				returnL.setResponseData(returnList);
			} else {
				returnL.setResponseCode(ResponseMessageMap.responseCodeNotOk);
				returnL.setResponseMessage(ResponseMessageMap.noRecord);
			}
		} catch (Exception ex) {
			logger.error("error in getFinanceDtl service " + ex.getMessage());
		}

		return returnL;
	}

	@Override
	public ResponseAsList retrievePRA(RetrievePraRequest retrievePraReq) {
		ResponseAsList returnL = new ResponseAsList();
		try {
			List<GetPraDtlEntity> returnList = null;
			String poId = "";
			if(retrievePraReq.getPoId().equalsIgnoreCase("getAll")) {
				poId = "%%";
			}else {
				poId = retrievePraReq.getPoId();
			}
			String pmHdrId = "";
			if(retrievePraReq.getPmHdrId().equalsIgnoreCase("getAll")) {
				pmHdrId = "%%";
			}else {
				pmHdrId = retrievePraReq.getPmHdrId();
			}
			String desiCode = iDesignTaskDAO.getEmpDesinationCode(retrievePraReq.getEmpId(), retrievePraReq.getTenantId());
			returnList = iPraDAO.getPraHdrListByPmHdrId(pmHdrId, poId, retrievePraReq.getTenantId());
			boolean praCancelDesignation = isPraCancelDesignation(desiCode, retrievePraReq.getTenantId());

				// Detail lines + version check for all PRAs in one query each (was 2 queries per PRA)
				List<String> praIds = new ArrayList<>();
				for (GetPraDtlEntity row : returnList) {
					praIds.add(row.getPraId());
				}
				Map<String, List<PraDtlListEntity>> praDtlMap = iPraDAO.getPraSubListByPraIds(praIds, retrievePraReq.getTenantId());
				Map<String, String> verCheckMap = iPraDAO.getVerCheckByPraIds(praIds, retrievePraReq.getTenantId());
				// Lifecycle / approve-button lookups depend only on the PRA's status (same employee, doc type,
				// tenant for the whole list), so they are worked out once per status instead of once per PRA
				Map<String, PraStageInfo> stageByStatus = new HashMap<>();

				for(int i =0;i<returnList.size();i++) {
					GetPraDtlEntity row = returnList.get(i);
					List<PraDtlListEntity> praDtl = praDtlMap.getOrDefault(row.getPraId(), new ArrayList<>());
					row.setDtl(praDtl);
					row.setVerCheck(verCheckMap.getOrDefault(row.getPraId(), "0"));
					row.setPraCancelEnable(isPraCancelAllowed(row.getStatus(), row.getIsCompleted(),
							row.getIsLatest(), praCancelDesignation) ? "1" : "0");
					row.setPraDownloadEnable(isPraDownloadAllowed(row.getStatus(),
							row.getIsCompleted(), row.getIsLatest()) ? "1" : "0");

					String stageKey = row.getStatus() + "|" + row.getTenantId();
					PraStageInfo stage = stageByStatus.get(stageKey);
					if (stage == null) {
						stage = loadPraStageInfo(row.getStatus(), row.getTenantId(), desiCode, retrievePraReq);
						stageByStatus.put(stageKey, stage);
					}
					List<DocumentStatusMstEntity> currSeqDocLifeCycleMstList = stage.currSeqDocLifeCycleMstList;
					List<DocumentStatusMstEntity> docLifeCycleMstList = stage.docLifeCycleMstList;
					if (docLifeCycleMstList.size() > 0) {
						// Next Status column: next lifecycle stage for every row, blank once the PRA is
						// cancelled, completed or already at the last stage
						if (!"0".equals(row.getIsLatest())
								&& !"1".equals(row.getIsCompleted())
								&& !"1".equals(currSeqDocLifeCycleMstList.get(0).getLastSeq())) {
							row.setNextStatusDesc(docLifeCycleMstList.get(0).getNextSeqStatusDesc());
						}
						if (stage.approveBtnEnable > 0) {
							row.setIsApproval("True");
						} else {
							row.setIsApproval("False");
						}
						// Closed PRA (completed) has no next stage to approve, so no next-stage button
						if(stage.approveNextBtnEnable>0 && !"1".equals(row.getIsCompleted())) {
							row.setDocStatusMst(docLifeCycleMstList);
						}
					}
				}
				
			if (returnList.size() > 0) {
				returnL.setResponseCode(ResponseMessageMap.responseCodeOk);
				returnL.setResponseMessage(ResponseMessageMap.success);
				returnL.setResponseData(returnList);
			} else {
				returnL.setResponseCode(ResponseMessageMap.responseCodeNotOk);
				returnL.setResponseMessage(ResponseMessageMap.noRecord);
			}
		} catch (Exception ex) {
			logger.error("error in retrievePRA service " + ex.getMessage());
		}

		return returnL;
	}

	@Override
	public ResponseAsMessage udpatePraHdrSeq(UdpatePraHdrSeqRequest updatePraHdrSeq) {
		ResponseAsMessage returnList = new ResponseAsMessage();
		List<DocumentStatusMstEntity> currSeqDocLifeCycleMstList = new ArrayList<DocumentStatusMstEntity>();

		try {
			String isLast  = "0";
			if(updatePraHdrSeq.getIslast() != null && !updatePraHdrSeq.getIslast().equalsIgnoreCase("")) {
					isLast = updatePraHdrSeq.getIslast();
			}
			// Previous Stage: the target must still be the CANCEL_SEQ of the PRA's current stage, so a stale
			// screen or a double click can't send the PRA back twice or move one that was already approved/cancelled.
			if ("1".equals(updatePraHdrSeq.getIsPrevStage())) {
				Map<String, Object> praStatus = iPraDAO.getPraCurrentStatus(updatePraHdrSeq.getPraId());
				String expectedSeq = null;
				if (praStatus != null && !"1".equals(String.valueOf(praStatus.get("IS_COMPLETED")))
						&& !"0".equals(String.valueOf(praStatus.get("IS_LATEST")))) {
					List<DocumentStatusMstEntity> praCurrRow = stageManagementDAO.getDocDtlcurrentSeqByDocGrp("DC077",
							String.valueOf(praStatus.get("STATUS")), updatePraHdrSeq.getTenantId(), "default");
					if (praCurrRow != null && praCurrRow.size() > 0) {
						expectedSeq = praCurrRow.get(0).getCancelSeq();
					}
				}
				if (expectedSeq == null || expectedSeq.trim().isEmpty() || !expectedSeq.equals(updatePraHdrSeq.getSeq())) {
					returnList.setResponseCode(ResponseMessageMap.failToupdateCode);
					returnList.setResponseMessage("This PRA has already moved to another stage. Please refresh and try again.");
					return returnList;
				}
			} else {
				// Approve/next stage: a stale screen or a second approver can't move a PRA that is already closed
				Map<String, Object> praStatus = iPraDAO.getPraCurrentStatus(updatePraHdrSeq.getPraId());
				if (praStatus != null && "1".equals(String.valueOf(praStatus.get("IS_COMPLETED")))) {
					returnList.setResponseCode(ResponseMessageMap.failToupdateCode);
					returnList.setResponseMessage("This PRA has already moved to another stage. Please refresh and try again.");
					return returnList;
				}
			}
			currSeqDocLifeCycleMstList = stageManagementDAO.getDocDtlcurrentSeqByDocGrp("DC077",
					updatePraHdrSeq.getSeq(), updatePraHdrSeq.getTenantId(), "default");
				int updatePraHdr = iPraDAO.updatePraHdrSeq(updatePraHdrSeq.getSeq(),updatePraHdrSeq.getSeqDesc(),currSeqDocLifeCycleMstList.get(0).getLastSeq(),CommonMethod.getCurrentDateTime(),updatePraHdrSeq.getPraId());
				 List<String> messageList = new ArrayList<>();
				 messageList.add(updatePraHdrSeq.getPraCode());
//				 messageList.add(projCode);
				 
				 String nextApprDesig = iIndentUploadDAO.getIndentNxtAppDesc("DC077", updatePraHdrSeq.getSeq(), "default",updatePraHdrSeq.getTenantId());
				 int mstId =iPraDAO.getMstId(updatePraHdrSeq.getPmHdrId());
				 
				 int projectCode =iPraDAO.getProjId(updatePraHdrSeq.getPmHdrId());
				 messageList.add(updatePraHdrSeq.getPoNo());
				 messageList.add(String.valueOf(projectCode));

				  if(updatePraHdr>0) {
//					  if(currSeqDocLifeCycleMstList.get(0).getLastSeq().equals("0")){
//						  iPraDAO.insertPraStatusDtl(updatePraHdrSeq.getPraId(), updatePraHdrSeq.getSeq(), updatePraHdrSeq.getSeqDesc(), updatePraHdrSeq.getTenantId(), updatePraHdrSeq.getRemarks(), updatePraHdrSeq.getEmpId());
//					  }
					  iPraDAO.insertPraStatusDtl(updatePraHdrSeq.getPraId(), updatePraHdrSeq.getSeq(), updatePraHdrSeq.getSeqDesc(), updatePraHdrSeq.getTenantId(), updatePraHdrSeq.getRemarks(), updatePraHdrSeq.getEmpId());
//					  if(updatePraHdrSeq.getIsPrevStage().equals("1")){
//						  commonNotifyMethod.InvokeNotificationMethod(1, 56, null,updatePraHdrSeq.getTenantId() , messageList,new ArrayList<>() , "1", updatePraHdrSeq.getProcessCode(), String.valueOf(mstId), nextApprDesig);
//						  commonNotifyMethod.InvokeApprovalDesigMethod(updatePraHdrSeq.getProcessCode(),
//								  "DC077",  String.valueOf(mstId) , updatePraHdrSeq.getPmHdrId(), updatePraHdrSeq.getTenantId(),
//								  "", nextApprDesig ,updatePraHdrSeq.getEnqId(),updatePraHdrSeq.getPraCode());
//					  }
					  commonNotifyMethod.InvokeNotificationMethod(1, 56, null,updatePraHdrSeq.getTenantId() , messageList,new ArrayList<>() , "1", updatePraHdrSeq.getProcessCode(), String.valueOf(mstId), nextApprDesig);
//						commonNotifyMethod.InvokeApprovalDesigMethod(updatePraHdrSeq.getProcessCode(),
//								"DC077",  String.valueOf(mstId) , updatePraHdrSeq.getPmHdrId(), updatePraHdrSeq.getTenantId(),
//								"", nextApprDesig ,updatePraHdrSeq.getEnqId(),updatePraHdrSeq.getPraCode());
					  commonNotifyMethod.InvokeApprovalDesigMethod(updatePraHdrSeq.getProcessCode(),
							  "DC077", updatePraHdrSeq.getPraId(), updatePraHdrSeq.getPmHdrId(), updatePraHdrSeq.getTenantId(),
							  "", nextApprDesig ,updatePraHdrSeq.getEnqId(),updatePraHdrSeq.getPraCode());

					  returnList.setResponseCode(ResponseMessageMap.responseCodeOk);
						returnList.setResponseMessage(ResponseMessageMap.successUpdated);

						String lastSeqFlag = currSeqDocLifeCycleMstList.get(0).getLastSeq();
						if (lastSeqFlag != null && lastSeqFlag.equalsIgnoreCase("1")) {
							try {
								List<String> praIndentDtlIds = iPraDAO.getIndentDtlId(updatePraHdrSeq.getPraId(), updatePraHdrSeq.getTenantId());
								for (String praIndentDtlId : praIndentDtlIds) {
									if (praIndentDtlId != null && !praIndentDtlId.isEmpty()) {
										indentGroupDAO.updateLastUpdatedDateTime(praIndentDtlId, "PRA_COMPLETED_DATETIME", CommonMethod.getCurrentDateTime(), updatePraHdrSeq.getTenantId());
									}
								}
							} catch (Exception praCompleteEx) {
								logger.error("PraService udpatePraHdrSeq - PRA_COMPLETED_DATETIME update failed: " + praCompleteEx);
							}
							try {
								String indentId = poDao.getIndentIdByPraId(updatePraHdrSeq.getPraId(), updatePraHdrSeq.getTenantId());
								if (indentId != null && !indentId.isEmpty()) {
									int uncoveredItems = poDao.getUncoveredNonInventoryCount(indentId, updatePraHdrSeq.getTenantId());
									int incompletePras = poDao.getUncompletedPraCountByIndentId(indentId, updatePraHdrSeq.getTenantId());
									// NEW-flow: getUncoveredNonInventoryCount only checks that each line is on an
									// approved PO, not the qty - don't close while the indent still has un-grouped qty.
									boolean newFlowPending = "NEW".equalsIgnoreCase(indentUploadDAO.getCostFlowTypeByIndentId(indentId))
											&& indentGroupDAO.getPendingUngroupedItemCount(indentId, updatePraHdrSeq.getTenantId()) > 0;
									if (uncoveredItems == 0 && incompletePras == 0 && !newFlowPending) {
										String closeSeq = poDao.getTenantPropertyVal(updatePraHdrSeq.getTenantId(), "INDENT_CLOSE_SEQ");
										List<DocumentStatusMstEntity> closeSeqList = stageManagementDAO.getDocDtlcurrentSeq("DC018", closeSeq, updatePraHdrSeq.getTenantId());
										if (closeSeqList != null && closeSeqList.size() > 0) {
											poDao.updateIntentHdrSeqAndStatus("", closeSeqList.get(0).getCurrSequence(),
													closeSeqList.get(0).getDocStatus(), Integer.parseInt(indentId), "1");
											poDao.updateindentClose(indentId);
										}
									}
								}
							} catch (Exception indentCloseEx) {
								logger.error("PraService udpatePraHdrSeq - indent close failed: " + indentCloseEx);
							}
						}
				  }else {
					  returnList.setResponseCode(ResponseMessageMap.failToupdateCode);
						returnList.setResponseMessage(ResponseMessageMap.failToupdateMsg);
				  }


		} catch (Exception ex) {
			logger.error("PraService Service Method Error " + ex);
		}
		return returnList;
	}

	@Override
	public ResponseAsList getGrnLinesByPoId(GetGrnHdrRequest getGrnHdrRequest) {
		ResponseAsList returnList = new ResponseAsList();
		try {
			List<GrnDtlsEntity> grnList = iPraDAO.getGrnLinesByPoId(getGrnHdrRequest.getPoId(), getGrnHdrRequest.getTenantId());
			returnList.setResponseData(grnList);
			returnList.setResponseCode(grnList.isEmpty() ? ResponseMessageMap.responseCodeNotOk : ResponseMessageMap.responseCodeOk);
			returnList.setResponseMessage(grnList.isEmpty() ? ResponseMessageMap.noRecord : ResponseMessageMap.success);
		} catch (Exception ex) {
			logger.error("getGrnLinesByPoId service error " + ex);
		}
		return returnList;
	}

	@Override
	public ResponseAsList getPraHistoryByPoId(GetGrnHdrRequest getGrnHdrRequest) {
		ResponseAsList returnList = new ResponseAsList();
		try {
			List<PraDtlsHistoryEntity> praList = iPraDAO.getPraHistoryByPoId(getGrnHdrRequest.getPoId(), getGrnHdrRequest.getTenantId());
			returnList.setResponseData(praList);
			returnList.setResponseCode(praList.isEmpty() ? ResponseMessageMap.responseCodeNotOk : ResponseMessageMap.responseCodeOk);
			returnList.setResponseMessage(praList.isEmpty() ? ResponseMessageMap.noRecord : ResponseMessageMap.success);
		} catch (Exception ex) {
			logger.error("getPraHistoryByPoId service error " + ex);
		}
		return returnList;
	}
}
