import { ElMessageBox } from 'element-plus'

/**
 * 统一确认弹窗：用户点击取消/关闭时返回 false 而非抛出未处理 Promise 拒绝。
 */
export async function confirmAction(message: string, title = '确认操作', confirmButtonText = '确定'): Promise<boolean> {
  try {
    await ElMessageBox.confirm(message, title, {
      type: 'warning',
      confirmButtonText,
      cancelButtonText: '取消'
    })
    return true
  } catch {
    return false
  }
}
