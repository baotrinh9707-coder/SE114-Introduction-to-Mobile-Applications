import type { components } from './schema';

type S = components['schemas'];

export type TokenResponse = S['TokenResponse'];
export type TotpEnrollment = S['TotpEnrollmentResponse'];
export type AdminRole = NonNullable<S['StaffView']['roles']>[number];
export type AccountStatus = NonNullable<S['AdminUserResponse']['status']>;

export type StatisticsReport = S['StatisticsReport'];
export type StatisticsBucket = S['StatisticsBucket'];
export type Granularity = NonNullable<S['StatisticsReport']['granularity']>;

export type AdminUser = S['AdminUserResponse'];
export type User360 = S['User360'];
export type ReportLine = S['ReportLine'];
export type DisputeLine = S['DisputeLine'];
export type VerificationAttempt = S['VerificationAttempt'];
export type TransactionSnapshot = S['TransactionSnapshot'];
export type CurrentReputation = S['CurrentReputation'];

export type QueueItem = S['QueueItem'];
export type ReportStatus = NonNullable<QueueItem['status']>;
export type ReportTargetType = NonNullable<QueueItem['targetType']>;
export type ReportDetail = S['ReportDetail'];
export type ReportAction = NonNullable<S['ReportDecisionRequest']['action']>;
export type ReportDecisionRequest = S['ReportDecisionRequest'];
export type BulkReportDecisionRequest = S['BulkReportDecisionRequest'];
export type StaffAssignee = S['StaffAssignee'];

export type SanctionView = S['SanctionView'];
export type AdminSanctionView = S['AdminSanctionView'];
export type SanctionType = NonNullable<SanctionView['type']>;
export type SanctionStatus = NonNullable<SanctionView['status']>;
export type IssueSanctionRequest = S['IssueSanctionRequest'];
export type AppealView = S['AppealView'];
export type AppealStatus = NonNullable<AppealView['status']>;
export type AppealDetail = S['AppealDetail'];

export type AdminDisputeView = S['AdminDisputeView'];
export type DisputeStatus = NonNullable<AdminDisputeView['status']>;
export type DisputeType = NonNullable<AdminDisputeView['type']>;
export type DisputeAction = NonNullable<S['DisputeResolutionRequest']['actions']>[number];
export type DisputeResolutionRequest = S['DisputeResolutionRequest'];
export type TranscriptLine = S['TranscriptLine'];
export type EvidenceView = S['EvidenceView'];
export type UploadTicket = S['UploadTicket'];
export type EvidenceImageView = S['EvidenceImageView'];

export type FinancePayment = S['FinancePayment'];
export type FinanceRefund = S['FinanceRefund'];
export type PayoutBatchSummary = S['PayoutBatchSummary'];
export type PayoutBatch = S['PayoutBatch'];
export type PayoutLine = S['PayoutLine'];

export type StaffView = S['StaffView'];
export type CreateStaffRequest = S['CreateStaffRequest'];
export type AuditEntry = S['AuditEntryView'];

export interface CursorPage<T> {
  items?: T[];
  nextCursor?: string | null;
  hasMore?: boolean;
}
