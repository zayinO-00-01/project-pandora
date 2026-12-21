<script setup>
import { computed, ref } from 'vue';
import { mallKey } from './mall-orders';

const props = defineProps({ rows: { type: Array, required: true }, busy: Boolean });
const emit = defineEmits(['edit']);
const page = ref(0);
const pageSize = 20;
const pages = computed(() => Math.ceil(props.rows.length / pageSize));
const visible = computed(() => props.rows.slice(page.value * pageSize, (page.value + 1) * pageSize));
const products = { GENERAL: '普通商品', MEMBERSHIP: '商城会员', ANNUAL_CARD: '演出年卡' };
const statuses = { UNPAID: '未支付', PAID: '已支付', PARTIAL_REFUND: '部分退款', REFUNDED: '已退款' };
const refunded = row => row.status === 'PARTIAL_REFUND' || row.status === 'REFUNDED';
function copyProduct(row) {
  for (const other of props.rows) {
    if (other.description === row.description) other.product = row.product;
  }
  emit('edit');
}
</script>

<template>
  <p>请核对商品类型和支付状态。已支付订单补填实际支付日期，退款订单另填累计退款金额及本次退款日期。</p>
  <p>没有会员编号的订单会单独匹配。确认属于同一会员的订单可填相同编号，或在下方选择已有档案。</p>
  <div class="table-scroll">
    <table class="mall-preview">
      <thead><tr><th>订单</th><th>商品</th><th>金额与状态</th><th>支付与退款</th><th>会员</th></tr></thead>
      <tbody>
        <tr v-for="row in visible" :key="row.row">
          <td><strong>第 {{ row.row }} 行 · {{ row.number || '无订单编号' }}</strong><br>{{ row.buyer }}<br>{{ row.orderedAt.replace('T', ' ') }}</td>
          <td>
            {{ row.description }}
            <label>商品类型<select v-model="row.product" :disabled="busy" @change="emit('edit')">
              <option v-for="(label, value) in products" :key="value" :value="value">{{ label }}</option>
            </select></label>
            <button type="button" class="text-button" :disabled="busy" @click="copyProduct(row)">应用到同名商品</button>
          </td>
          <td>
            订单金额 {{ row.orderAmount }} 元<br>原表实付 {{ row.exportedReceived }} 元
            <div v-if="row.cashback">合作返现 {{ row.cashback }} 元</div>
            <label>支付状态<select v-model="row.status" :disabled="busy" @change="emit('edit')">
              <option value="">请选择</option>
              <option v-for="(label, value) in statuses" :key="value" :value="value">{{ label }}</option>
            </select></label>
            <small>{{ row.originalStatus }}</small>
          </td>
          <td>
            <template v-if="row.status && row.status !== 'UNPAID'">
              <label>原实付金额（元）<input v-model.trim="row.received" inputmode="decimal" maxlength="12" :disabled="busy" @input="emit('edit')"></label>
              <label>支付日期<input v-model="row.paidOn" type="date" :disabled="busy" @input="emit('edit')"></label>
              <template v-if="refunded(row)">
                <label>累计退款金额（元）<input v-model.trim="row.refund" inputmode="decimal" maxlength="12" :disabled="busy" @input="emit('edit')"></label>
                <label>退款日期<input v-model="row.refundedOn" type="date" :disabled="busy" @input="emit('edit')"></label>
              </template>
            </template>
          </td>
          <td>
            <p v-if="row.originalKey">原会员编号：{{ row.originalKey }} · 负责人编号：{{ row.originalOwner }}</p>
            <label v-else>会员编号<input v-model.trim="row.member" maxlength="78" :disabled="busy" @input="emit('edit')"></label>
            <small>{{ mallKey(row) }}</small>
            <label v-if="row.product === 'MEMBERSHIP'">会员到期日<input v-model="row.expiresOn" type="date" :disabled="busy" @input="emit('edit')"></label>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
  <div v-if="pages > 1" class="crm-actions">
    <button type="button" class="button secondary" :disabled="busy || !page" @click="page--">上一页</button>
    <span>第 {{ page + 1 }} / {{ pages }} 页</span>
    <button type="button" class="button secondary" :disabled="busy || page + 1 === pages" @click="page++">下一页</button>
  </div>
</template>

<style scoped>
.mall-preview th, .mall-preview td { vertical-align: top; }
.mall-preview td { min-width: 9rem; overflow-wrap: anywhere; }
.mall-preview label { display: block; margin: .4rem 0; }
.mall-preview label input, .mall-preview label select { display: block; width: 100%; }
</style>
