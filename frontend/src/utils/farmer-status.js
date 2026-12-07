/** 农户状态的统一显示文案；实际角色和权限始终由后端数据库决定。 */
export const isCertifiedFarmer = user => user?.role === 'FARMER' && user?.farmerStatus === 'APPROVED';
export const farmerStatusText = status => ({
  NONE: '未申请', PENDING: '待审核', APPROVED: '审核通过', REJECTED: '审核驳回',
  REVOKED: '身份已撤销', WITHDRAWN: '已主动放弃'
}[status] || '未知状态');
export const farmerResultTitle = status => ({
  PENDING: '农户入驻申请正在审核中', APPROVED: '农户入驻申请已通过', REJECTED: '农户入驻申请未通过',
  REVOKED: '农户身份已被管理员撤销', WITHDRAWN: '你已主动放弃农户身份'
}[status] || '农户身份状态');
export const farmerResultType = status => status === 'APPROVED' ? 'success'
  : ['REJECTED', 'REVOKED'].includes(status) ? 'warning' : 'info';
