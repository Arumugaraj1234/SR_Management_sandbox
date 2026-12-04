package com.vmfg.general.services.impl;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.vmfg.design.dao.impl.IndentUploadDAO;
import com.vmfg.design.entity.GetIndentDtlEntity;
import com.vmfg.finance.dao.interfaces.IPraDAO;
import com.vmfg.finance.request.UdpatePraHdrSeqRequest;
import com.vmfg.finance.services.interfaces.IPraService;
import com.vmfg.design.request.TenantEmpRequest;
import com.vmfg.design.request.UpdateHdrRequest;
import com.vmfg.design.services.impl.IndentUploadService;
import com.vmfg.general.dao.impl.StageManagementDAO;
import com.vmfg.general.dao.interfaces.INotificationGeneralDAO;
import com.vmfg.general.entity.ApprovalDesignationEntity;
import com.vmfg.general.entity.DocumentStatusMstEntity;
import com.vmfg.general.entity.NotificationDtlsResponse;
import com.vmfg.general.entity.NotificationEventGroup;
import com.vmfg.general.entity.NotificationReqEntity;
import com.vmfg.general.request.DirectApprovalRequest;
import com.vmfg.general.response.ResponseAsList;
import com.vmfg.general.response.ResponseAsMessage;
import com.vmfg.general.response.ResponseMessageMap;
import com.vmfg.general.services.interfaces.INotificationGeneralService;
import com.vmfg.project.dao.interfaces.IBudgetExcessSheetDAO;
import com.vmfg.project.service.impl.BudgetExcessSheetService;
import com.vmfg.quality.dao.interfaces.IQualityInspectionDAO;
import com.vmfg.quality.services.impl.QualityInspectionService;
import com.vmfg.sales.dao.impl.UploadManagementDAO;
import com.vmfg.scm.dao.impl.IndentGroupDAO;
import com.vmfg.scm.dao.interfaces.IPoDAO;
import com.vmfg.scm.request.UpdateSeqAndStatusRequest;
import com.vmfg.scm.services.impl.IndentGroupService;
import com.vmfg.scm.services.impl.PoService;
import com.vmfg.task.dao.impl.DesignTaskDAO;

@Service
public class NotificationGeneralService implements INotificationGeneralService {
	private static final Logger logger = LoggerFactory.getLogger(NotificationGeneralService.class);

	@Autowired
	INotificationGeneralDAO iNotificationGeneralDAO;

    @Autowired
    IndentUploadDAO indentUploadDAO;
    
    @Autowired
    DesignTaskDAO DesignTaskDAO;
    
    @Autowired
    StageManagementDAO StageManagementDAO;
    
    @Autowired
    UploadManagementDAO uploadManagementDAO;
    
    @Autowired
    IndentGroupDAO iIndentGroupDAO;
    
    @Autowired
    IBudgetExcessSheetDAO iBudgetExcessSheetDAO;
    
    @Autowired
    IQualityInspectionDAO iQualityInspectionDAO;
    
    @Autowired
    IndentUploadService indentUploadService;
    
    @Autowired
    IndentGroupService indentGroupService;
    
    @Autowired
    BudgetExcessSheetService budgetExcessSheetService;
    
    @Autowired
    PoService poService;
    
    @Autowired
    QualityInspectionService qualityInspectionService;
    
    @Autowired
    IPoDAO iPoDAO;

    @Autowired
    IPraDAO iPraDAO;

    @Autowired
    IPraService iPraService;

	@Override
	public ResponseAsList getNotificationDetails(TenantEmpRequest tenantEmpRequest) {
		ResponseAsList resp = new ResponseAsList();
		List<NotificationReqEntity> NotificationReqList = null;
		List<NotificationDtlsResponse> Notify=new ArrayList<NotificationDtlsResponse>();
		NotificationDtlsResponse ObjNotify=new NotificationDtlsResponse();
		
		try {
			String TENANT_ID = tenantEmpRequest.getTenantID();
			String empId=tenantEmpRequest.getEmpId();
			NotificationReqList=iNotificationGeneralDAO.getNotifyDtlList(TENANT_ID,empId);
			
			 Map<String, List<NotificationReqEntity>> groupedByEvent = NotificationReqList.stream()
		                .collect(Collectors.groupingBy(NotificationReqEntity::getEvent));

		        List<NotificationEventGroup> result = groupedByEvent.entrySet().stream()
		                .map(entry -> new NotificationEventGroup(entry.getKey(), entry.getValue()))
		                .collect(Collectors.toList());
		        int countVal=iNotificationGeneralDAO.getNotifyCount(TENANT_ID,empId);
		        ObjNotify.setCount(countVal);
		        ObjNotify.setList(result);
		        Notify.add(ObjNotify);
			if (result.size() > 0) {
				resp.setResponseCode(ResponseMessageMap.responseCodeOk);
				resp.setResponseMessage(ResponseMessageMap.success);
				resp.setResponseData(Notify);
			} else {
				resp.setResponseCode(ResponseMessageMap.responseCodeNotOk);
				resp.setResponseMessage(ResponseMessageMap.noRecord);
				resp.setResponseData(Notify);
			}
			
		}catch(Exception ex) {
			logger.error("getNotificationDetails error "+ex);
		}
		return resp;
	}

	@Override
	public ResponseAsMessage updateNotificationDtls(TenantEmpRequest tenantEmpRequest) {
		logger.info("updateNotificationDtls  method start");
		ResponseAsMessage returnnMsg = null;
		try {
			String TENANT_ID = tenantEmpRequest.getTenantID();
			String EMP_ID = tenantEmpRequest.getEmpId();
			if ((!TENANT_ID.isEmpty()) &&  !EMP_ID.isEmpty()) {
			returnnMsg=iNotificationGeneralDAO.updateNotificationDetails(TENANT_ID,EMP_ID);
			}
			
		}catch(Exception ex) {
			logger.info("updateNotificationDtls  method Error "+ex);
		}
		return returnnMsg;
		
	}

	@Override
	public ResponseAsList getApprovalDesigDtls(TenantEmpRequest tenantEmpRequest) {
		ResponseAsList resp = new ResponseAsList();
		List<ApprovalDesignationEntity> resList=new ArrayList<>();

		try {
			String TENANT_ID = tenantEmpRequest.getTenantID();
			String EMP_ID = tenantEmpRequest.getEmpId();
			String empDesc=iNotificationGeneralDAO.getEmpDesinationCode(TENANT_ID,EMP_ID);
			resList=iNotificationGeneralDAO.getApprovalList(TENANT_ID,empDesc);
			
			List<ApprovalDesignationEntity> filterList = resList.stream()
					   .filter(item -> !item.getPmId().isEmpty())
					   .collect(Collectors.toList());
			resList = resList.stream()
					.filter(item -> item.getPmId().isEmpty())
					.collect(Collectors.toList());
			
			if(filterList.size() > 0) {
				for(ApprovalDesignationEntity obj : filterList) {
		 			
					String tableName = iNotificationGeneralDAO.getTableNameforNotification("bgrn", obj.getPmId());
					if(!tableName.equalsIgnoreCase("NA")) {
					// Enquiry Validated: listed only while the enquiry is still at that stage and not Lost / No Bid
					if ("DC002".equalsIgnoreCase(obj.getDocTypeCode())
							&& !iNotificationGeneralDAO.isEnquiryLiveAtDocStage(obj.getRefId(), "DC002", TENANT_ID)) {
						continue;
					}
					// Design Individual Task: listed only while the task is live and this login has its next stage
					if ("DC014".equalsIgnoreCase(obj.getDocTypeCode()) && !isDesignTaskActionable(obj.getRefId(), TENANT_ID, EMP_ID)) {
						continue;
					}
					if ("DC077".equalsIgnoreCase(obj.getDocTypeCode())) {
						addPraNotificationRow(obj, TENANT_ID, EMP_ID, tableName, resList);
						continue;
					}
//						if(obj.getProjectId().isEmpty()) {
//							resList.add(obj);
//						}else {
//							int rec = iNotificationGeneralDAO.getNotificationRec(tableName, obj.getProjectId(), obj.getPmId(),EMP_ID );
//							if(rec > 0) {
//								resList.add(obj);
//							}
//						}
						
//					}
					
					BigDecimal allocatedValue = BigDecimal.ZERO;
					int approveBtnEnable = 0; String availableValue = ""; String targetValue = "";
					String docGroup = ""; int currentSeq = 0; String qIHdrId = ""; String poId = "";
					ApprovalDesignationEntity resentity = new ApprovalDesignationEntity();
					List<GetIndentDtlEntity> lst = new ArrayList<GetIndentDtlEntity>();
					GetIndentDtlEntity getList = new GetIndentDtlEntity();
					List<DocumentStatusMstEntity> docLifeCycleMstList = new ArrayList<DocumentStatusMstEntity>();
//					DocumentStatusMstEntity docList = new DocumentStatusMstEntity();
					List<DocumentStatusMstEntity> currSeqDocLifeCycleMstList = new ArrayList<DocumentStatusMstEntity>();
//					
					if(obj.getDocTypeCode().equalsIgnoreCase("DC018")) {

						 currentSeq = indentUploadDAO.getCurrentSeqByIndentId(obj.getRefId(),
									TENANT_ID);
						 if(currentSeq>0) {
						 allocatedValue = indentUploadDAO.getindentBudgetval(obj.getRefId());
						 availableValue = indentUploadDAO.getAvailableValue(obj.getRefId());
						 targetValue = indentUploadDAO.getTargetValue(obj.getRefId());
						 getList.setCostFlowType(indentUploadDAO.getCostFlowTypeByIndentId(obj.getRefId()));

						 docGroup = indentUploadDAO.getIndentTypeCodeByIndentId(obj.getRefId(),
								TENANT_ID);
						 }
					}else if(obj.getDocTypeCode().equalsIgnoreCase("DC038")) {
						
						currentSeq = indentUploadDAO.getCurIndentGrpSeq(obj.getRefId());
						if(currentSeq>0) {
						String vendorQualified= iIndentGroupDAO.getVendorQualified(obj.getRefId());
						
						String basicTotalCol=""; 
						if(!vendorQualified.equalsIgnoreCase("NA")) {
							if(vendorQualified.equalsIgnoreCase("L1")) {
								basicTotalCol="L1_FINAL_SUB_TOTAL";
							}else if(vendorQualified.equalsIgnoreCase("L2")) {
								basicTotalCol="L2_FINAL_SUB_TOTAL";
							}else  {
								basicTotalCol="L3_FINAL_SUB_TOTAL";
							}
							String getIgHdrId= iIndentGroupDAO.getIgHdrId(obj.getRefId(),TENANT_ID);
							String indentId = iIndentGroupDAO.getIndentIdByIgHdrId(getIgHdrId);
							 targetValue = indentUploadDAO.getTargetValue(indentId);
							 allocatedValue = new BigDecimal(iIndentGroupDAO.venDtlBasicCost(getIgHdrId,basicTotalCol));
							getList.setAllocatedValue(allocatedValue.toString());
							getList.setTargetValue(targetValue);
							getList.setCostFlowType(indentUploadDAO.getCostFlowTypeByIndentId(indentId));
						}else {
							getList.setAllocatedValue("0");
							getList.setTargetValue("0");
						}
						      if(obj.getIsInternal().equalsIgnoreCase("1")) {
							     docGroup = getScsDocGroup(getList.getAllocatedValue(),TENANT_ID, obj.getDocTypeCode(),"8");
						      }else {
							     docGroup = getScsDocGroup(getList.getAllocatedValue(),TENANT_ID, obj.getDocTypeCode(),"5");
						      }	
						}
					}else if(obj.getDocTypeCode().equalsIgnoreCase("DC039")) {

						currentSeq = iBudgetExcessSheetDAO.getCurrSeqForBudgetExcess(obj.getRefId());
						if(currentSeq>0) {
					    String excess = iBudgetExcessSheetDAO.getExcessValue(obj.getRefId());
					    if(obj.getIsInternal().equalsIgnoreCase("1")) {
					    	docGroup = getDocGroup(excess,TENANT_ID,"8");
					      }else {
					    	  docGroup = getDocGroup(excess,TENANT_ID,"3");
					      }	
						targetValue = iBudgetExcessSheetDAO.getTargetValue(obj.getRefId());
						allocatedValue = new BigDecimal(iBudgetExcessSheetDAO.getActualValue(obj.getRefId()));
						}
 
					}else if(obj.getDocTypeCode().equalsIgnoreCase("DC044")) {

						 currentSeq = indentUploadDAO.getCurrentSeqByPoId(obj.getRefId(), TENANT_ID);
						 if(currentSeq>0) {
						 int getIntentId = iPoDAO.retriveIndentId(obj.getRefId());
						 docGroup = indentUploadDAO.getIndentTypeCodeByIndentId(String.valueOf(getIntentId),
								TENANT_ID);
						 } 
					}
					else if(obj.getDocTypeCode().equalsIgnoreCase("DC068")) {

						currentSeq = Integer.valueOf(iQualityInspectionDAO.getCurrSeqForQInspection(obj.getRefId(),"1"));
						if(currentSeq>0) {
							if(obj.getProjectId() != null) {
							    poId = iQualityInspectionDAO.getPoId(obj.getProjectId(), obj.getRefId(), TENANT_ID);	
							}
							qIHdrId = iQualityInspectionDAO.getCurrSeqForQInspection(obj.getRefId(),"2");
							if(qIHdrId.equalsIgnoreCase("0")) {
								qIHdrId = null;
							}
						}
					}
		
						if(currentSeq>0 &&  obj.getDocTypeCode().equalsIgnoreCase("DC018") ||
								currentSeq>0 && obj.getDocTypeCode().equalsIgnoreCase("DC039")) {
							docLifeCycleMstList = DesignTaskDAO.getNextSeqandStatusByDoc(currentSeq, obj.getDocTypeCode(), TENANT_ID,docGroup);	
					
					     	currSeqDocLifeCycleMstList = StageManagementDAO.getDocDtlcurrentSeqByDocGrp(obj.getDocTypeCode(),
								String.valueOf(currentSeq), TENANT_ID,docGroup);
						
						if (docLifeCycleMstList.size() > 0 ) {

							String designCode = uploadManagementDAO.getDesigCodeByEmpId(EMP_ID,
									TENANT_ID);

							approveBtnEnable = indentUploadDAO.getApprovebtnEnable(designCode, docGroup,
									TENANT_ID, obj.getDocTypeCode(), docLifeCycleMstList.get(0).getCurrSequence());
							if (approveBtnEnable == 1) {
								// curr seq
								docLifeCycleMstList.get(0).setDocTypeDesc(indentUploadDAO
										.getDocTypeDescByDocType(docLifeCycleMstList.get(0).getDocType(), TENANT_ID));
								docLifeCycleMstList.get(0)
										.setDocStatusDesc(DesignTaskDAO.getStatusByDesc(
												indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
														docLifeCycleMstList.get(0).getCurrSequence(), TENANT_ID, obj.getDocTypeCode(), docGroup),
												TENANT_ID));// Current seq docStatus

								// Previous Seq
								docLifeCycleMstList.get(0).setPreviousSeq(String.valueOf(currentSeq));
								docLifeCycleMstList.get(0).setPreviousSeqStatusCode(indentUploadDAO
										.getStatusCodebySeqAndDocTypeByDocGrp(String.valueOf(currentSeq), TENANT_ID, obj.getDocTypeCode(), docGroup));

								docLifeCycleMstList.get(0).setPreviousSeqStatusDesc(
										DesignTaskDAO.getStatusByDesc(indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
												String.valueOf(currentSeq), TENANT_ID, obj.getDocTypeCode(), docGroup), TENANT_ID));

								if (docLifeCycleMstList.get(0).getNextSeq() != null
										&& !docLifeCycleMstList.get(0).getNextSeq().equalsIgnoreCase("")) {
									docLifeCycleMstList.get(0)
											.setNextSeqStatusCode(indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
													docLifeCycleMstList.get(0).getNextSeq(), TENANT_ID, obj.getDocTypeCode(), docGroup));

									docLifeCycleMstList.get(0).setNextSeqStatusDesc(DesignTaskDAO.getStatusByDesc(
											indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
													String.valueOf(docLifeCycleMstList.get(0).getNextSeq()), TENANT_ID, obj.getDocTypeCode(), docGroup),
											TENANT_ID));
								}

								// cancel seq
								if (currSeqDocLifeCycleMstList.get(0).getCancelSeq() != null) {
									docLifeCycleMstList.get(0).setCancelSeq(currSeqDocLifeCycleMstList.get(0).getCancelSeq());
									docLifeCycleMstList.get(0)
											.setCancelStatusCode(indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
													currSeqDocLifeCycleMstList.get(0).getCancelSeq(), TENANT_ID, obj.getDocTypeCode(), docGroup));

									docLifeCycleMstList.get(0).setCancelStatusDesc(DesignTaskDAO.getStatusByDesc(
											indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
													currSeqDocLifeCycleMstList.get(0).getCancelSeq(), TENANT_ID, obj.getDocTypeCode(), docGroup),
											TENANT_ID));
								}

								getList.setDocLifeCycleMstList(docLifeCycleMstList);
							}
						
						}
						
						// Notification Center shows a document only while this login has its next stage to act on;
						// once approved / moved on / closed it has served its purpose (View-only rows are no longer listed)
						if (approveBtnEnable != 1) {
							continue;
						}
						if(obj.getProjectId().isEmpty()) {
						    getList.setApproveBtnEnable(approveBtnEnable);
//						    getList.setPoId(null);
							getList.setAllocatedValue(allocatedValue.toString());
							getList.setAvilablevalue(availableValue);
							getList.setTargetValue(targetValue);
							getList.setSeq(String.valueOf(currentSeq));
							lst.add(getList);
							resentity.setIndentDtl(lst);
							resentity.setDnAppId(obj.getDnAppId());
							resentity.setDnDtlId(obj.getDnDtlId());
							resentity.setRefId(obj.getRefId());
	                        resentity.setRefCode(obj.getRefCode());
	                        resentity.setDocTypeCode(obj.getDocTypeCode());
	                        resentity.setDocTypeDesc(obj.getDocTypeDesc());
	                        resentity.setPmId(obj.getPmId());
	                        resentity.setProjectCode(obj.getProjectCode());
	                        resentity.setProjectId(obj.getProjectId());
	                        resentity.setProjectName(obj.getProjectName());
	                        resentity.setCustomerName(obj.getCustomerName());
	                        resentity.setInsertedDate(obj.getInsertedDate());
	                        resentity.setIsInternal(obj.getIsInternal());
	                        resentity.setMstId("0");
	                        resentity.setEnquiryId(obj.getEnquiryId());
	                        resentity.setEnquiryCode(obj.getEnquiryCode());
							resList.add(resentity);	
//							resList.add(obj);
						}else {
							int rec = iNotificationGeneralDAO.getNotificationRec(tableName, obj.getProjectId(), obj.getPmId(),EMP_ID, "1");
							if(rec > 0) {
								    getList.setApproveBtnEnable(approveBtnEnable);
									getList.setAllocatedValue(allocatedValue.toString());
									getList.setAvilablevalue(availableValue);
									getList.setTargetValue(targetValue);
									getList.setSeq(String.valueOf(currentSeq));
									getList.setPoId(poId);
									lst.add(getList);
									resentity.setIndentDtl(lst);
									resentity.setDnAppId(obj.getDnAppId());
									resentity.setDnDtlId(obj.getDnDtlId());
									resentity.setRefId(obj.getRefId());
			                        resentity.setRefCode(obj.getRefCode());
			                        resentity.setDocTypeCode(obj.getDocTypeCode());
			                        resentity.setDocTypeDesc(obj.getDocTypeDesc());
			                        resentity.setPmId(obj.getPmId());
			                        resentity.setProjectCode(obj.getProjectCode());
			                        resentity.setProjectId(obj.getProjectId());
			                        resentity.setProjectName(obj.getProjectName());
			                        resentity.setMstId(String.valueOf(iNotificationGeneralDAO.getNotificationRec(tableName, obj.getProjectId(), obj.getPmId(),EMP_ID, "2" )));
			                        resentity.setCustomerName(obj.getCustomerName());
			                        resentity.setInsertedDate(obj.getInsertedDate());
			                        resentity.setEnquiryId(obj.getEnquiryId());
			                        resentity.setEnquiryCode(obj.getEnquiryCode());
			                        resentity.setIsInternal(obj.getIsInternal());
									resList.add(resentity);
//								resList.add(obj);
							}
						}		
					}else if(currentSeq>0 &&  obj.getDocTypeCode().equalsIgnoreCase("DC038")) {
						String processDoc ="";
						if(obj.getIsInternal().equalsIgnoreCase("1")) {
							processDoc = "8";
						}else{
							processDoc = "5";
						}
						docLifeCycleMstList = DesignTaskDAO.getNextSeqandStatusByDoc(currentSeq, obj.getDocTypeCode(), TENANT_ID,docGroup,processDoc);	
						
				     	currSeqDocLifeCycleMstList = StageManagementDAO.getDocDtlcurrentSeqByDocGrp(obj.getDocTypeCode(),
							String.valueOf(currentSeq), TENANT_ID,docGroup,processDoc);
					
					if (docLifeCycleMstList.size() > 0 ) {

						String designCode = uploadManagementDAO.getDesigCodeByEmpId(EMP_ID,
								TENANT_ID);

						approveBtnEnable = indentUploadDAO.getApprovebtnEnable(designCode, docGroup,processDoc,
								TENANT_ID, obj.getDocTypeCode(), docLifeCycleMstList.get(0).getCurrSequence());
						if (approveBtnEnable == 1) {
							// curr seq
							docLifeCycleMstList.get(0).setDocTypeDesc(indentUploadDAO
									.getDocTypeDescByDocType(docLifeCycleMstList.get(0).getDocType(), TENANT_ID));
							docLifeCycleMstList.get(0)
									.setDocStatusDesc(DesignTaskDAO.getStatusByDesc(
											indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
													docLifeCycleMstList.get(0).getCurrSequence(), TENANT_ID, obj.getDocTypeCode(), docGroup,processDoc),
											TENANT_ID));// Current seq docStatus

							// Previous Seq
							docLifeCycleMstList.get(0).setPreviousSeq(String.valueOf(currentSeq));
							docLifeCycleMstList.get(0).setPreviousSeqStatusCode(indentUploadDAO
									.getStatusCodebySeqAndDocTypeByDocGrp(String.valueOf(currentSeq), TENANT_ID, obj.getDocTypeCode(), docGroup,processDoc));

							docLifeCycleMstList.get(0).setPreviousSeqStatusDesc(
									DesignTaskDAO.getStatusByDesc(indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
											String.valueOf(currentSeq), TENANT_ID, obj.getDocTypeCode(), docGroup,processDoc), TENANT_ID));

							if (docLifeCycleMstList.get(0).getNextSeq() != null
									&& !docLifeCycleMstList.get(0).getNextSeq().equalsIgnoreCase("")) {
								docLifeCycleMstList.get(0)
										.setNextSeqStatusCode(indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
												docLifeCycleMstList.get(0).getNextSeq(), TENANT_ID, obj.getDocTypeCode(), docGroup,processDoc));

								docLifeCycleMstList.get(0).setNextSeqStatusDesc(DesignTaskDAO.getStatusByDesc(
										indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
												String.valueOf(docLifeCycleMstList.get(0).getNextSeq()), TENANT_ID, obj.getDocTypeCode(), docGroup,processDoc),
										TENANT_ID));
							}

							// cancel seq
							if (currSeqDocLifeCycleMstList.get(0).getCancelSeq() != null) {
								docLifeCycleMstList.get(0).setCancelSeq(currSeqDocLifeCycleMstList.get(0).getCancelSeq());
								docLifeCycleMstList.get(0)
										.setCancelStatusCode(indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
												currSeqDocLifeCycleMstList.get(0).getCancelSeq(), TENANT_ID, obj.getDocTypeCode(), docGroup,processDoc));

								docLifeCycleMstList.get(0).setCancelStatusDesc(DesignTaskDAO.getStatusByDesc(
										indentUploadDAO.getStatusCodebySeqAndDocTypeByDocGrp(
												currSeqDocLifeCycleMstList.get(0).getCancelSeq(), TENANT_ID, obj.getDocTypeCode(), docGroup,processDoc),
										TENANT_ID));
							}

							getList.setDocLifeCycleMstList(docLifeCycleMstList);
						}
					
					}
					
					// Notification Center shows a document only while this login has its next stage to act on;
					// once approved / moved on / closed it has served its purpose (View-only rows are no longer listed)
					if (approveBtnEnable != 1) {
						continue;
					}
					if(obj.getProjectId().isEmpty()) {
					    getList.setApproveBtnEnable(approveBtnEnable);
//					    getList.setPoId(null);
						getList.setAllocatedValue(allocatedValue.toString());
						getList.setAvilablevalue(availableValue);
						getList.setTargetValue(targetValue);
						getList.setSeq(String.valueOf(currentSeq));
						lst.add(getList);
						resentity.setIndentDtl(lst);
						resentity.setDnAppId(obj.getDnAppId());
						resentity.setDnDtlId(obj.getDnDtlId());
						resentity.setRefId(obj.getRefId());
                        resentity.setRefCode(obj.getRefCode());
                        resentity.setDocTypeCode(obj.getDocTypeCode());
                        resentity.setDocTypeDesc(obj.getDocTypeDesc());
                        resentity.setPmId(obj.getPmId());
                        resentity.setProjectCode(obj.getProjectCode());
                        resentity.setProjectId(obj.getProjectId());
                        resentity.setProjectName(obj.getProjectName());
                        resentity.setCustomerName(obj.getCustomerName());
                        resentity.setInsertedDate(obj.getInsertedDate());
                        resentity.setIsInternal(obj.getIsInternal());
                        resentity.setMstId("0");
                        resentity.setEnquiryId(obj.getEnquiryId());
                        resentity.setEnquiryCode(obj.getEnquiryCode());
						resList.add(resentity);	
//						resList.add(obj);
					}else {
						int rec = iNotificationGeneralDAO.getNotificationRec(tableName, obj.getProjectId(), obj.getPmId(),EMP_ID, "1");
						if(rec > 0) {
							    getList.setApproveBtnEnable(approveBtnEnable);
								getList.setAllocatedValue(allocatedValue.toString());
								getList.setAvilablevalue(availableValue);
								getList.setTargetValue(targetValue);
								getList.setSeq(String.valueOf(currentSeq));
								getList.setPoId(poId);
								lst.add(getList);
								resentity.setIndentDtl(lst);
								resentity.setDnAppId(obj.getDnAppId());
								resentity.setDnDtlId(obj.getDnDtlId());
								resentity.setRefId(obj.getRefId());
		                        resentity.setRefCode(obj.getRefCode());
		                        resentity.setDocTypeCode(obj.getDocTypeCode());
		                        resentity.setDocTypeDesc(obj.getDocTypeDesc());
		                        resentity.setPmId(obj.getPmId());
		                        resentity.setProjectCode(obj.getProjectCode());
		                        resentity.setProjectId(obj.getProjectId());
		                        resentity.setProjectName(obj.getProjectName());
		                        resentity.setMstId(String.valueOf(iNotificationGeneralDAO.getNotificationRec(tableName, obj.getProjectId(), obj.getPmId(),EMP_ID, "2" )));
		                        resentity.setCustomerName(obj.getCustomerName());
		                        resentity.setInsertedDate(obj.getInsertedDate());
		                        resentity.setEnquiryId(obj.getEnquiryId());
		                        resentity.setEnquiryCode(obj.getEnquiryCode());
		                        resentity.setIsInternal(obj.getIsInternal());
								resList.add(resentity);
//							resList.add(obj);
						}
					}				
					}else if(currentSeq>0 && obj.getDocTypeCode().equalsIgnoreCase("DC044") || currentSeq>0 && obj.getDocTypeCode().equalsIgnoreCase("DC068")) {
						 currSeqDocLifeCycleMstList = StageManagementDAO.getDocDtlcurrentSeq(obj.getDocTypeCode(), String.valueOf(currentSeq), TENANT_ID);
							
							docLifeCycleMstList= DesignTaskDAO.getNextSeqandStatus(currentSeq,obj.getDocTypeCode(), TENANT_ID);
							if(docLifeCycleMstList.size()>0) {
								
								String designCode = uploadManagementDAO.getDesigCodeByEmpId(EMP_ID, TENANT_ID);
		
								approveBtnEnable = indentUploadDAO.getApprovebtnEnable(designCode, "default", TENANT_ID, obj.getDocTypeCode(), docLifeCycleMstList.get(0).getCurrSequence());
								
								if (approveBtnEnable == 1) {
									// curr seq
									docLifeCycleMstList.get(0).setDocTypeDesc(indentUploadDAO.getDocTypeDescByDocType(docLifeCycleMstList.get(0).getDocType(), TENANT_ID));
									docLifeCycleMstList.get(0)
									.setDocStatusDesc(DesignTaskDAO.getStatusByDesc(indentUploadDAO.getStatusCodebySeqAndDocType(
										docLifeCycleMstList.get(0).getCurrSequence(), TENANT_ID, obj.getDocTypeCode()), TENANT_ID));// Current seq docStatus
	
									// Previous Seq
									docLifeCycleMstList.get(0).setPreviousSeq(currSeqDocLifeCycleMstList.get(0).getCurrSequence());
									docLifeCycleMstList.get(0).setPreviousSeqStatusCode(indentUploadDAO
											.getStatusCodebySeqAndDocType(currSeqDocLifeCycleMstList.get(0).getCurrSequence(),  TENANT_ID, obj.getDocTypeCode()));
		
									docLifeCycleMstList.get(0).setPreviousSeqStatusDesc(
											DesignTaskDAO.getStatusByDesc(currSeqDocLifeCycleMstList.get(0).getDocStatus(), TENANT_ID));
								
									// cancel seq
									if (currSeqDocLifeCycleMstList.get(0).getCancelSeq() != null) {
										docLifeCycleMstList.get(0).setCancelSeq(currSeqDocLifeCycleMstList.get(0).getCancelSeq());
										docLifeCycleMstList.get(0)
										.setCancelStatusCode(indentUploadDAO.getStatusCodebySeqAndDocType(
												currSeqDocLifeCycleMstList.get(0).getCancelSeq(), TENANT_ID, obj.getDocTypeCode()));
		
										docLifeCycleMstList.get(0).setCancelStatusDesc(DesignTaskDAO.getStatusByDesc(
												indentUploadDAO.getStatusCodebySeqAndDocType(
														currSeqDocLifeCycleMstList.get(0).getCancelSeq(), TENANT_ID, obj.getDocTypeCode()), TENANT_ID));
									}
									
									getList.setDocLifeCycleMstList(docLifeCycleMstList);
								}
							}
							// Notification Center shows a document only while this login has its next stage to act on;
							// once approved / moved on / closed it has served its purpose (View-only rows are no longer listed)
							if (approveBtnEnable != 1) {
								continue;
							}
							if(obj.getProjectId().isEmpty()) {
								getList.setSeq(String.valueOf(currentSeq));
								getList.setAllocatedValue("0");
								getList.setTargetValue("0");
								getList.setPoId(null);
								lst.add(getList);
								resentity.setIndentDtl(lst);
								resentity.setDnAppId(obj.getDnAppId());
								resentity.setDnDtlId(obj.getDnDtlId());
								resentity.setRefId(obj.getRefId() + " - " +qIHdrId);
		                        resentity.setRefCode(obj.getRefCode());
		                        resentity.setDocTypeCode(obj.getDocTypeCode());
		                        resentity.setDocTypeDesc(obj.getDocTypeDesc());
		                        resentity.setPmId(obj.getPmId());
		                        resentity.setProjectCode(obj.getProjectCode());
		                        resentity.setProjectId(obj.getProjectId());
		                        resentity.setProjectName(obj.getProjectName());
		                        resentity.setCustomerName(obj.getCustomerName());
		                        resentity.setInsertedDate(obj.getInsertedDate());
		                        resentity.setEnquiryId(obj.getEnquiryId());
		                        resentity.setEnquiryCode(obj.getEnquiryCode());
		                        resentity.setMstId("0");
		                        resentity.setIsInternal(obj.getIsInternal());
								resList.add(resentity);
//								resList.add(obj);
							}else {
								int rec = iNotificationGeneralDAO.getNotificationRec(tableName, obj.getProjectId(), obj.getPmId(),EMP_ID, "1" );
								if(rec > 0) {
									getList.setSeq(String.valueOf(currentSeq));
									getList.setAllocatedValue("0");
									getList.setTargetValue("0");
									getList.setPoId(poId);
									lst.add(getList);
									resentity.setIndentDtl(lst);
									resentity.setDnAppId(obj.getDnAppId());
									resentity.setDnDtlId(obj.getDnDtlId());
									resentity.setRefId(obj.getRefId() + " - " +qIHdrId);
			                        resentity.setRefCode(obj.getRefCode());
			                        resentity.setDocTypeCode(obj.getDocTypeCode());
			                        resentity.setDocTypeDesc(obj.getDocTypeDesc());
			                        resentity.setPmId(obj.getPmId());
			                        resentity.setProjectCode(obj.getProjectCode());
			                        resentity.setProjectId(obj.getProjectId());
			                        resentity.setProjectName(obj.getProjectName());
			                        resentity.setCustomerName(obj.getCustomerName());
			                        resentity.setInsertedDate(obj.getInsertedDate());
			                        resentity.setEnquiryId(obj.getEnquiryId());
			                        resentity.setEnquiryCode(obj.getEnquiryCode());
			                        resentity.setIsInternal(obj.getIsInternal());
			                        resentity.setMstId(String.valueOf(iNotificationGeneralDAO.getNotificationRec(tableName, obj.getProjectId(), obj.getPmId(),EMP_ID, "2")));
									resList.add(resentity);
//									resList.add(obj);
								}
							}
					}else {
						// Group A types (Indent / PJS / Budget Excess / PO / Inspection) reach here only when the
						// document has no live stage (closed / cancelled) - nothing left to act on, so not listed
						if (obj.getDocTypeCode().matches("(?i)DC018|DC038|DC039|DC044|DC068")) {
							continue;
						}
						if(obj.getProjectId().isEmpty()) {
							resList.add(obj);
						}else {
							int rec = iNotificationGeneralDAO.getNotificationRec(tableName, obj.getProjectId(), obj.getPmId(),EMP_ID, "1" );
 				        	if(rec > 0) {
								resList.add(obj);
							}
						}
					}	
					}
				}	
			}

			if (resList.size() > 0) {
				resp.setResponseCode(ResponseMessageMap.responseCodeOk);
				resp.setResponseMessage(ResponseMessageMap.success);
				resp.setResponseData(resList);
			} else {
				resp.setResponseCode(ResponseMessageMap.responseCodeNotOk);
				resp.setResponseMessage(ResponseMessageMap.noRecord);
				resp.setResponseData(resList);
			}
		}catch(Exception ex) {
			logger.info("getApprovalDesigDtls  method Error "+ex);

		}
		return resp;
	}
	
	// DC014 Design Individual Task: actionable when the task still exists, is not completed, and this login's
	// designation is an approver of the task's next lifecycle stage (same rule as the other documents)
	private boolean isDesignTaskActionable(String teDtlId, String tenantId, String empId) {
		int currentSeq = iNotificationGeneralDAO.getDesignTaskLiveSeq(teDtlId, tenantId);
		if (currentSeq < 0) {
			return true;
		}
		if (currentSeq == 0) {
			return false;
		}
		List<DocumentStatusMstEntity> nextRow = DesignTaskDAO.getNextSeqandStatus(currentSeq, "DC014", tenantId);
		if (nextRow == null || nextRow.isEmpty()) {
			return false;
		}
		String designCode = uploadManagementDAO.getDesigCodeByEmpId(empId, tenantId);
		return indentUploadDAO.getApprovebtnEnableByCurr(designCode, tenantId, "DC014", nextRow.get(0).getCurrSequence()) > 0;
	}

	private static String praText(Object val) {
		return val == null ? "" : val.toString();
	}

	// PRA (DC077) notification row. Next-stage authority is worked out exactly like PraService.retrievePRA;
	// the screen then shows Approve only when that next stage has IS_EDITABLE = 0 (document lifecycle rule,
	// same as the other documents). Closed or cancelled PRAs get no next stage, so they are not listed.
	private void addPraNotificationRow(ApprovalDesignationEntity obj, String tenantId, String empId, String tableName,
			List<ApprovalDesignationEntity> resList) {
		try {
			String mstId = "0";
			if (!obj.getProjectId().isEmpty()) {
				int rec = iNotificationGeneralDAO.getNotificationRec(tableName, obj.getProjectId(), obj.getPmId(), empId, "1");
				if (rec <= 0) {
					return;
				}
				mstId = String.valueOf(
						iNotificationGeneralDAO.getNotificationRec(tableName, obj.getProjectId(), obj.getPmId(), empId, "2"));
			}

			GetIndentDtlEntity getList = new GetIndentDtlEntity();
			getList.setAllocatedValue("0");
			getList.setTargetValue("0");
			int currentSeq = 0;
			Map<String, Object> pra = iPraDAO.getPraNotifyInfo(obj.getRefId());
			if (pra != null && !"1".equals(praText(pra.get("IS_COMPLETED"))) && !"0".equals(praText(pra.get("IS_LATEST")))) {
				try {
					currentSeq = Integer.parseInt(praText(pra.get("STATUS")).trim());
				} catch (NumberFormatException nfe) {
					currentSeq = 0;
				}
				getList.setPraPoCode(praText(pra.get("PO_CODE")));
				getList.setPraAmountPayable(praText(pra.get("AMOUNT_PAYABLE")));
			}
			getList.setSeq(String.valueOf(currentSeq));

			if (currentSeq > 0) {
				List<DocumentStatusMstEntity> currRow = StageManagementDAO.getDocDtlcurrentSeq("DC077",
						String.valueOf(currentSeq), tenantId);
				List<DocumentStatusMstEntity> nextRow = DesignTaskDAO.getNextSeqandStatus(currentSeq, "DC077", tenantId);
				if (currRow != null && currRow.size() > 0 && nextRow != null && nextRow.size() > 0) {
					String designCode = uploadManagementDAO.getDesigCodeByEmpId(empId, tenantId);
					int approveNextBtnEnable = indentUploadDAO.getApprovebtnEnableByCurr(designCode, tenantId, "DC077",
							nextRow.get(0).getCurrSequence());
					if (approveNextBtnEnable > 0) {
						DocumentStatusMstEntity next = nextRow.get(0);
						next.setDocTypeDesc(indentUploadDAO.getDocTypeDescByDocType("DC077", tenantId));
						next.setDocStatusDesc(DesignTaskDAO.getStatusByDesc(
								indentUploadDAO.getStatusCodebySeqAndDocType(next.getCurrSequence(), tenantId, "DC077"),
								tenantId));
						next.setPreviousSeq(String.valueOf(currentSeq));
						next.setPreviousSeqStatusCode(currRow.get(0).getDocStatus());
						next.setPreviousSeqStatusDesc(DesignTaskDAO.getStatusByDesc(currRow.get(0).getDocStatus(), tenantId));
						String cancelSeq = currRow.get(0).getCancelSeq();
						if (cancelSeq != null && !cancelSeq.trim().isEmpty()) {
							next.setCancelSeq(cancelSeq);
							next.setCancelStatusCode(indentUploadDAO.getStatusCodebySeqAndDocType(cancelSeq, tenantId, "DC077"));
							next.setCancelStatusDesc(DesignTaskDAO.getStatusByDesc(
									indentUploadDAO.getStatusCodebySeqAndDocType(cancelSeq, tenantId, "DC077"), tenantId));
						} else {
							next.setCancelSeq(null);
						}
						getList.setApproveBtnEnable(1);
						getList.setDocLifeCycleMstList(nextRow);
					}
				}
			}

			// Listed only while this login has the PRA's next stage to act on; completed / cancelled / already
			// approved / waiting on another designation (e.g. PM Approved awaiting payment) are not listed
			if (getList.getApproveBtnEnable() != 1) {
				return;
			}
			List<GetIndentDtlEntity> lst = new ArrayList<GetIndentDtlEntity>();
			lst.add(getList);
			ApprovalDesignationEntity resentity = new ApprovalDesignationEntity();
			resentity.setIndentDtl(lst);
			resentity.setDnAppId(obj.getDnAppId());
			resentity.setDnDtlId(obj.getDnDtlId());
			resentity.setRefId(obj.getRefId());
			resentity.setRefCode(obj.getRefCode());
			resentity.setDocTypeCode(obj.getDocTypeCode());
			resentity.setDocTypeDesc(obj.getDocTypeDesc());
			resentity.setPmId(obj.getPmId());
			resentity.setProjectCode(obj.getProjectCode());
			resentity.setProjectId(obj.getProjectId());
			resentity.setProjectName(obj.getProjectName());
			resentity.setCustomerName(obj.getCustomerName());
			resentity.setInsertedDate(obj.getInsertedDate());
			resentity.setEnquiryId(obj.getEnquiryId());
			resentity.setEnquiryCode(obj.getEnquiryCode());
			resentity.setIsInternal(obj.getIsInternal());
			resentity.setMstId(mstId);
			resList.add(resentity);
		} catch (Exception ex) {
			logger.error("addPraNotificationRow Error for PRA " + obj.getRefId() + " : " + ex);
		}
	}

	// Approve / Previous Stage on a PRA from the Notification Center. The stage is re-checked on the server
	// (the PRA must still be at the stage the popup was opened for), then the same PraService.udpatePraHdrSeq
	// the PRA screen uses is called, so status history and next-approver notifications behave the same.
	private ResponseAsMessage approvePraFromNotification(DirectApprovalRequest req) {
		ResponseAsMessage msg = new ResponseAsMessage();
		String staleMsg = "This PRA has already moved to another stage. Please refresh and try again.";
		String tenantId = req.getTenantId();
		Map<String, Object> pra = iPraDAO.getPraNotifyInfo(req.getHdrId());
		if (pra == null || "1".equals(praText(pra.get("IS_COMPLETED"))) || "0".equals(praText(pra.get("IS_LATEST")))) {
			msg.setResponseCode(ResponseMessageMap.failToupdateCode);
			msg.setResponseMessage(staleMsg);
			return msg;
		}
		int currentSeq;
		try {
			currentSeq = Integer.parseInt(praText(pra.get("STATUS")).trim());
		} catch (NumberFormatException nfe) {
			msg.setResponseCode(ResponseMessageMap.failToupdateCode);
			msg.setResponseMessage(staleMsg);
			return msg;
		}
		List<DocumentStatusMstEntity> currRow = StageManagementDAO.getDocDtlcurrentSeq("DC077", String.valueOf(currentSeq),
				tenantId);
		List<DocumentStatusMstEntity> nextRow = DesignTaskDAO.getNextSeqandStatus(currentSeq, "DC077", tenantId);
		if (currRow == null || currRow.isEmpty() || nextRow == null || nextRow.isEmpty()) {
			msg.setResponseCode(ResponseMessageMap.failToupdateCode);
			msg.setResponseMessage(staleMsg);
			return msg;
		}
		String target = req.getCurrentseq() == null ? "" : req.getCurrentseq().trim();
		String nextSeq = nextRow.get(0).getCurrSequence();
		String cancelSeq = currRow.get(0).getCancelSeq();
		boolean isApprove = target.equals(nextSeq);
		boolean isPrev = !isApprove && cancelSeq != null && !cancelSeq.trim().isEmpty() && target.equals(cancelSeq.trim());
		if (!isApprove && !isPrev) {
			msg.setResponseCode(ResponseMessageMap.failToupdateCode);
			msg.setResponseMessage(staleMsg);
			return msg;
		}
		String designCode = uploadManagementDAO.getDesigCodeByEmpId(req.getEmpId(), tenantId);
		if (indentUploadDAO.getApprovebtnEnableByCurr(designCode, tenantId, "DC077", nextSeq) <= 0) {
			msg.setResponseCode(ResponseMessageMap.failToupdateCode);
			msg.setResponseMessage("You are not authorised to approve this PRA stage.");
			return msg;
		}
		if (isApprove && !"0".equals(nextRow.get(0).getIsEditable())) {
			msg.setResponseCode(ResponseMessageMap.failToupdateCode);
			msg.setResponseMessage("This PRA stage must be approved from the PRA screen.");
			return msg;
		}
		if (isPrev && (req.getRemarks() == null || req.getRemarks().trim().isEmpty())) {
			msg.setResponseCode(ResponseMessageMap.failToupdateCode);
			msg.setResponseMessage("Please enter remarks for sending the PRA to the previous stage");
			return msg;
		}

		UdpatePraHdrSeqRequest upd = new UdpatePraHdrSeqRequest();
		upd.setSeq(target);
		upd.setSeqDesc(isApprove ? nextRow.get(0).getDocStatus()
				: indentUploadDAO.getStatusCodebySeqAndDocType(target, tenantId, "DC077"));
		upd.setIslast(isApprove ? nextRow.get(0).getLastSeq() : "");
		upd.setTenantId(tenantId);
		upd.setPraId(req.getHdrId());
		upd.setPmHdrId(praText(pra.get("PM_HDR_ID")));
		upd.setProcessCode(req.getPmId());
		upd.setEnqId(praText(pra.get("ENQUIRY_ID")));
		upd.setPraCode(praText(pra.get("PRA_CODE")));
		upd.setPoNo(praText(pra.get("PO_ID")));
		upd.setEmpId(req.getEmpId());
		upd.setRemarks(req.getRemarks());
		upd.setIsPrevStage(isPrev ? "1" : null);
		return iPraService.udpatePraHdrSeq(upd);
	}

	private String getDocGroup(String excess, String tENANT_ID, String processCode) {
		String docGroup = "";
		try {
			BigDecimal exces=new BigDecimal(excess);
			List<String> docGroupList = iBudgetExcessSheetDAO.getDistinctDocGroup("DC039",tENANT_ID,processCode);
			if (docGroupList.size() > 0) {
				for (String docGrpVal : docGroupList) {
					if (exces.compareTo(new BigDecimal(docGrpVal)) <= 0) {
					    docGroup = docGrpVal;
					    break;
					}
				}
			}
		} catch (Exception ex) {
			logger.error("getDocGroup Error" + ex);
		}
		return docGroup;
	}

	public String getScsDocGroup(String val,String tenantId, String docType, String processDoc) {
		String docGroup = "";
		try {
			BigDecimal value=new BigDecimal(val);
			List<String> docGroupList = iIndentGroupDAO.getDistinctScsDocGroup(docType,tenantId,processDoc);
			if (docGroupList.size() > 0) {
				for (String docGrpVal : docGroupList) {
					if (value.compareTo(new BigDecimal(docGrpVal)) <= 0) {
					    docGroup = docGrpVal;
					    break;
					}
				}
			}
		} catch (Exception ex) {
			logger.error("getDocGroup Error" + ex);
		}
		return docGroup;
	}
	
	@Override
	public ResponseAsMessage getDirectApprovalDesignNotify(DirectApprovalRequest directApprovalReq) {
		ResponseAsMessage returnMessage = new ResponseAsMessage();

		try {
			if ("DC077".equalsIgnoreCase(directApprovalReq.getDocType())) {
				return approvePraFromNotification(directApprovalReq);
			}
			if(directApprovalReq.getDocType().equalsIgnoreCase("DC018")) {
				UpdateHdrRequest updateHdrReq= new UpdateHdrRequest();
				updateHdrReq.setCurrentseq(directApprovalReq.getCurrentseq());
				updateHdrReq.setDocType(directApprovalReq.getDocType());
				updateHdrReq.setEmpId(directApprovalReq.getEmpId());
				updateHdrReq.setIndentId(directApprovalReq.getHdrId());
				updateHdrReq.setMasterId(directApprovalReq.getMstId());
				updateHdrReq.setPmId(directApprovalReq.getPmId());
				updateHdrReq.setRemarks(directApprovalReq.getRemarks());
				updateHdrReq.setTenantId(directApprovalReq.getTenantId());
				
				returnMessage=indentUploadService.updateIndentHdrStatus(updateHdrReq);
				
			}else if(directApprovalReq.getDocType().equalsIgnoreCase("DC038")) {
				
				UpdateSeqAndStatusRequest updateHdrReq = new UpdateSeqAndStatusRequest();
				updateHdrReq.setCurrentseq(directApprovalReq.getCurrentseq());
				updateHdrReq.setDocTypeCode(directApprovalReq.getDocType());
				updateHdrReq.setEmpId(directApprovalReq.getEmpId());
				updateHdrReq.setHdrId(directApprovalReq.getHdrId());
				updateHdrReq.setMstId(directApprovalReq.getMstId());
				updateHdrReq.setPmId(directApprovalReq.getPmId());
				updateHdrReq.setRemarks(directApprovalReq.getRemarks());
				updateHdrReq.setEnquiryId(directApprovalReq.getEnquiryId());
				updateHdrReq.setPmHdrId(directApprovalReq.getPmHdrId());
				updateHdrReq.setTenantId(directApprovalReq.getTenantId());
				updateHdrReq.setDocGroup(directApprovalReq.getDocGroup());
				updateHdrReq.setProcessCode(directApprovalReq.getPmId());
				returnMessage = indentGroupService.updateScpSeqAndStatus(updateHdrReq);
				
			}else if (directApprovalReq.getDocType().equalsIgnoreCase("DC039")) {
				
				UpdateSeqAndStatusRequest updateHdrReq = new UpdateSeqAndStatusRequest();
				updateHdrReq.setCurrentseq(directApprovalReq.getCurrentseq());
				updateHdrReq.setDocTypeCode(directApprovalReq.getDocType());
				updateHdrReq.setEmpId(directApprovalReq.getEmpId());
				updateHdrReq.setHdrId(directApprovalReq.getHdrId());
				updateHdrReq.setMstId(directApprovalReq.getMstId());
				updateHdrReq.setPmId(directApprovalReq.getPmId());
				updateHdrReq.setRemarks(directApprovalReq.getRemarks());	
				updateHdrReq.setTenantId(directApprovalReq.getTenantId());
				updateHdrReq.setEnquiryId(directApprovalReq.getEnquiryId());
				updateHdrReq.setPmHdrId(directApprovalReq.getPmHdrId());
				updateHdrReq.setDocGroup(directApprovalReq.getDocGroup());
				
				returnMessage = budgetExcessSheetService.updateBudgetSheetExcessSeqAndStatus(updateHdrReq);
				
			}else if (directApprovalReq.getDocType().equalsIgnoreCase("DC044")) {
				UpdateSeqAndStatusRequest updateHdrReq = new UpdateSeqAndStatusRequest();
				updateHdrReq.setCurrentseq(directApprovalReq.getCurrentseq());
				updateHdrReq.setDocTypeCode(directApprovalReq.getDocType());
				updateHdrReq.setEmpId(directApprovalReq.getEmpId());
				updateHdrReq.setHdrId(directApprovalReq.getHdrId());
				updateHdrReq.setMstId(directApprovalReq.getMstId());
				updateHdrReq.setPmId(directApprovalReq.getPmId());
				updateHdrReq.setRemarks(directApprovalReq.getRemarks());
				updateHdrReq.setTenantId(directApprovalReq.getTenantId());
				updateHdrReq.setEnquiryId(directApprovalReq.getEnquiryId());
				updateHdrReq.setPmHdrId(directApprovalReq.getPmHdrId());
				updateHdrReq.setDocGroup(directApprovalReq.getDocGroup());
				
				returnMessage = poService.updatePoSeqAndStatus(updateHdrReq);
				
			}else if(directApprovalReq.getDocType().equalsIgnoreCase("DC068")){
				
				UpdateSeqAndStatusRequest updateHdrReq = new UpdateSeqAndStatusRequest(); 
				String qHdrId = directApprovalReq.getHdrId();
				String[] parts = qHdrId.split(" - ");
				qHdrId = parts[1];
				updateHdrReq.setCurrentseq(directApprovalReq.getCurrentseq());
				updateHdrReq.setDocTypeCode(directApprovalReq.getDocType());
				updateHdrReq.setEmpId(directApprovalReq.getEmpId());
				updateHdrReq.setHdrId(qHdrId);
				updateHdrReq.setMstId(directApprovalReq.getMstId());
				updateHdrReq.setPmId(directApprovalReq.getPmId());
				updateHdrReq.setRemarks(directApprovalReq.getRemarks());
				updateHdrReq.setTenantId(directApprovalReq.getTenantId());
				updateHdrReq.setEnquiryId(directApprovalReq.getEnquiryId());
				updateHdrReq.setPmHdrId(directApprovalReq.getPmHdrId());
				updateHdrReq.setDocGroup(directApprovalReq.getDocGroup());
				updateHdrReq.setPoId(directApprovalReq.getPoId());
				
				returnMessage = qualityInspectionService.updateQISeqAndStatus(updateHdrReq);
			}
		}catch(Exception ex) {
			logger.error("getDirectApprovalDesignNotify Error" + ex);	
		}
		return returnMessage;
	}
		
}
