/**
 * 省/市编码参考表（GB/T 2260 行政区划代码，供区域防串货规则/门店筛选选择器使用）。
 * 后端并无单独的行政区划字典接口，这里仅作为前端编码选择器静态参考，不承载任何业务数据。
 */
export interface RegionOption {
  code: string
  name: string
}

export const PROVINCES: RegionOption[] = [
  { code: '110000', name: '北京市' },
  { code: '120000', name: '天津市' },
  { code: '130000', name: '河北省' },
  { code: '140000', name: '山西省' },
  { code: '150000', name: '内蒙古自治区' },
  { code: '210000', name: '辽宁省' },
  { code: '220000', name: '吉林省' },
  { code: '230000', name: '黑龙江省' },
  { code: '310000', name: '上海市' },
  { code: '320000', name: '江苏省' },
  { code: '330000', name: '浙江省' },
  { code: '340000', name: '安徽省' },
  { code: '350000', name: '福建省' },
  { code: '360000', name: '江西省' },
  { code: '370000', name: '山东省' },
  { code: '410000', name: '河南省' },
  { code: '420000', name: '湖北省' },
  { code: '430000', name: '湖南省' },
  { code: '440000', name: '广东省' },
  { code: '450000', name: '广西壮族自治区' },
  { code: '460000', name: '海南省' },
  { code: '500000', name: '重庆市' },
  { code: '510000', name: '四川省' },
  { code: '520000', name: '贵州省' },
  { code: '530000', name: '云南省' },
  { code: '540000', name: '西藏自治区' },
  { code: '610000', name: '陕西省' },
  { code: '620000', name: '甘肃省' },
  { code: '630000', name: '青海省' },
  { code: '640000', name: '宁夏回族自治区' },
  { code: '650000', name: '新疆维吾尔自治区' }
]

export const CITIES: Record<string, RegionOption[]> = {
  '110000': [{ code: '110100', name: '北京市' }],
  '120000': [{ code: '120100', name: '天津市' }],
  '130000': [
    { code: '130100', name: '石家庄市' },
    { code: '130200', name: '唐山市' },
    { code: '130600', name: '保定市' }
  ],
  '140000': [
    { code: '140100', name: '太原市' },
    { code: '140200', name: '大同市' }
  ],
  '150000': [
    { code: '150100', name: '呼和浩特市' },
    { code: '150200', name: '包头市' }
  ],
  '210000': [
    { code: '210100', name: '沈阳市' },
    { code: '210200', name: '大连市' }
  ],
  '220000': [
    { code: '220100', name: '长春市' },
    { code: '220200', name: '吉林市' }
  ],
  '230000': [
    { code: '230100', name: '哈尔滨市' },
    { code: '230200', name: '齐齐哈尔市' }
  ],
  '310000': [{ code: '310100', name: '上海市' }],
  '320000': [
    { code: '320100', name: '南京市' },
    { code: '320200', name: '无锡市' },
    { code: '320500', name: '苏州市' }
  ],
  '330000': [
    { code: '330100', name: '杭州市' },
    { code: '330200', name: '宁波市' },
    { code: '330300', name: '温州市' },
    { code: '330400', name: '嘉兴市' },
    { code: '330600', name: '绍兴市' },
    { code: '331000', name: '台州市' }
  ],
  '340000': [
    { code: '340100', name: '合肥市' },
    { code: '340200', name: '芜湖市' }
  ],
  '350000': [
    { code: '350100', name: '福州市' },
    { code: '350200', name: '厦门市' },
    { code: '350500', name: '泉州市' }
  ],
  '360000': [
    { code: '360100', name: '南昌市' },
    { code: '360700', name: '赣州市' }
  ],
  '370000': [
    { code: '370100', name: '济南市' },
    { code: '370200', name: '青岛市' },
    { code: '370600', name: '烟台市' }
  ],
  '410000': [
    { code: '410100', name: '郑州市' },
    { code: '410300', name: '洛阳市' }
  ],
  '420000': [
    { code: '420100', name: '武汉市' },
    { code: '420500', name: '宜昌市' }
  ],
  '430000': [
    { code: '430100', name: '长沙市' },
    { code: '430400', name: '衡阳市' }
  ],
  '440000': [
    { code: '440100', name: '广州市' },
    { code: '440300', name: '深圳市' },
    { code: '440400', name: '珠海市' },
    { code: '440600', name: '佛山市' },
    { code: '441900', name: '东莞市' }
  ],
  '450000': [
    { code: '450100', name: '南宁市' },
    { code: '450300', name: '桂林市' }
  ],
  '460000': [
    { code: '460100', name: '海口市' },
    { code: '460200', name: '三亚市' }
  ],
  '500000': [{ code: '500100', name: '重庆市' }],
  '510000': [
    { code: '510100', name: '成都市' },
    { code: '510700', name: '绵阳市' }
  ],
  '520000': [
    { code: '520100', name: '贵阳市' },
    { code: '520300', name: '遵义市' }
  ],
  '530000': [
    { code: '530100', name: '昆明市' },
    { code: '530300', name: '曲靖市' }
  ],
  '540000': [{ code: '540100', name: '拉萨市' }],
  '610000': [
    { code: '610100', name: '西安市' },
    { code: '610400', name: '咸阳市' }
  ],
  '620000': [
    { code: '620100', name: '兰州市' },
    { code: '620200', name: '嘉峪关市' }
  ],
  '630000': [{ code: '630100', name: '西宁市' }],
  '640000': [{ code: '640100', name: '银川市' }],
  '650000': [
    { code: '650100', name: '乌鲁木齐市' },
    { code: '650200', name: '克拉玛依市' }
  ]
}

const PROVINCE_NAME_MAP = new Map(PROVINCES.map((p) => [p.code, p.name]))

export function provinceLabel(code: string | null | undefined): string {
  if (!code) {
    return '—'
  }
  return PROVINCE_NAME_MAP.get(code) ?? code
}

export function cityLabel(provinceCode: string | null | undefined, cityCode: string | null | undefined): string {
  if (!cityCode) {
    return '—'
  }
  const cities = provinceCode ? CITIES[provinceCode] ?? [] : []
  const matched = cities.find((c) => c.code === cityCode)
  if (matched) {
    return matched.name
  }
  for (const list of Object.values(CITIES)) {
    const found = list.find((c) => c.code === cityCode)
    if (found) {
      return found.name
    }
  }
  return cityCode
}

export function regionLabel(provinceCode: string | null | undefined, cityCode: string | null | undefined): string {
  const p = provinceLabel(provinceCode)
  const c = cityLabel(provinceCode, cityCode)
  if (p === '—' && c === '—') {
    return '—'
  }
  return c === '—' ? p : `${p} / ${c}`
}
