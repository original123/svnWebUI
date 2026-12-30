import { reactive } from 'vue'

/** 有没保存的修改时，离开页面前提醒 */
export const guard = reactive({ dirty: false })
