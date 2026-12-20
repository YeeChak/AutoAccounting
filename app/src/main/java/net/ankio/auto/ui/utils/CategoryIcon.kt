package net.ankio.auto.ui.utils

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import net.ankio.auto.R
import net.ankio.auto.ui.theme.TileTone
import java.util.Locale

/** Local artwork only. Never send these keys or drawable IDs to a ledger. */
internal enum class CategoryIcon(
    @get:DrawableRes val drawable: Int,
    @get:StringRes val label: Int,
    val tone: TileTone,
    private val aliases: String,
) {
    Dining(R.drawable.aa_cat_dining, R.string.aa_cat_dining, TileTone.Amber,
        "食品餐饮 餐饮美食 餐饮 吃饭 吃喝 餐费 食品 美食 饮食 三餐 食堂 餐馆 餐食 food dining restaurant meals"),
    Breakfast(R.drawable.aa_cat_breakfast, R.string.aa_cat_breakfast, TileTone.Amber,
        "早餐 早饭 早点 早茶 早午餐 breakfast brunch"),
    Lunch(R.drawable.aa_cat_lunch, R.string.aa_cat_lunch, TileTone.Amber,
        "午餐 中餐 午饭 中饭 工作餐 套餐 简餐 快餐 lunch"),
    Dinner(R.drawable.aa_cat_dinner, R.string.aa_cat_dinner, TileTone.Rose,
        "晚餐 晚饭 聚餐 正餐 夜宵 宵夜 晚宴 dinner supper"),
    Snack(R.drawable.aa_cat_snack, R.string.aa_cat_snack, TileTone.Amber,
        "休闲零食 零食 小吃 点心 加餐 蛋糕 甜品 甜点 面包 烘焙 冰淇淋 巧克力 snack snacks dessert"),
    Fresh(R.drawable.aa_cat_fresh, R.string.aa_cat_fresh, TileTone.Green,
        "水果生鲜 生鲜 水果 蔬菜 购菜 买菜 食材 菜市场 蔬菜水果 蔬果 groceries fruit produce"),
    Drink(R.drawable.aa_cat_drink, R.string.aa_cat_drink, TileTone.Violet,
        "饮料酒水 饮酒 酒水饮料 饮品饮料 饮料 饮品 酒水 奶茶 咖啡 茶饮 饮料奶茶 饮水 drinks drink beverages coffee"),
    Transport(R.drawable.aa_cat_transport, R.string.aa_cat_transport, TileTone.Blue,
        "出行交通 交通出行 交通 出行 车费 通勤 日常交通 transport transportation commute"),
    Bus(R.drawable.aa_cat_bus, R.string.aa_cat_bus, TileTone.Blue,
        "公共交通 公交 地铁 公交地铁 地铁公交 公交车 公共出行 公交费 公共汽车 市内交通 巴士 交通卡 轨道交通 公交卡 bus subway metro transit"),
    Taxi(R.drawable.aa_cat_taxi, R.string.aa_cat_taxi, TileTone.Amber,
        "打车租车 打车 出租车 网约车 租车 出租 滴滴 顺风车 拼车 的士 汽车 车租 金融租车 taxi uber cab"),
    Rail(R.drawable.aa_cat_rail, R.string.aa_cat_rail, TileTone.Blue,
        "火车高铁 高铁火车 高铁 火车 动车 铁路 火车票 高铁票 铁路出行 train rail railway"),
    Hotel(R.drawable.aa_cat_hotel, R.string.aa_cat_hotel, TileTone.Violet,
        "酒店住宿 住宿酒店 酒店 旅馆 民宿 住宿 宾馆 旅店 hotel lodging"),
    Flight(R.drawable.aa_cat_flight, R.string.aa_cat_flight, TileTone.Blue,
        "飞机 机票 航班 飞机票 航空 飞行 flight flights airfare"),
    Bike(R.drawable.aa_cat_bike, R.string.aa_cat_bike, TileTone.Green,
        "单车 骑行 共享单车 自行车 电动车 bike biking"),
    Fuel(R.drawable.aa_cat_fuel, R.string.aa_cat_fuel, TileTone.Amber,
        "燃油 油费 加油 汽油 充电 停车费 停车 fuel gas"),
    Personal(R.drawable.aa_cat_personal, R.string.aa_cat_personal, TileTone.Rose,
        "个人消费 个人支出 个人 个人用品 个人开销 personal"),
    Care(R.drawable.aa_cat_care, R.string.aa_cat_care, TileTone.Rose,
        "个人护理 美妆护肤 洗护用品 护肤 化妆品 美妆 理发 美容 美容美发 洗漱用品 beauty skincare"),
    Outfit(R.drawable.aa_cat_outfit, R.string.aa_cat_outfit, TileTone.Violet,
        "服饰鞋包 衣服 鞋包 服装 衣物 衣着 鞋子 衣服鞋包 衣裤鞋帽 服饰 购物服饰 clothing clothes fashion"),
    Entertain(R.drawable.aa_cat_entertain, R.string.aa_cat_entertain, TileTone.Violet,
        "休闲娱乐 娱乐休闲 娱乐 文娱 休闲 兴趣爱好 娱乐消费 recreation entertainment"),
    Culture(R.drawable.aa_cat_culture, R.string.aa_cat_culture, TileTone.Rose,
        "文娱活动 文化娱乐 演唱会 电影 看电影 演出 电影票 影院 影音娱乐 音乐 movie cinema theater"),
    Travel(R.drawable.aa_cat_travel, R.string.aa_cat_travel, TileTone.Green,
        "旅游休闲 旅游旅行 旅游 旅行 景点 度假 门票 旅游出行 差旅 travel vacation"),
    Game(R.drawable.aa_cat_game, R.string.aa_cat_game, TileTone.Violet,
        "游戏消费 游戏 游戏娱乐 游戏充值 电玩 手游 网游 games game gaming"),
    Health(R.drawable.aa_cat_health, R.string.aa_cat_health, TileTone.Rose,
        "健康医疗 医疗健康 医疗 健康 医药 医疗保健 医疗费 health healthcare"),
    Clinic(R.drawable.aa_cat_clinic, R.string.aa_cat_clinic, TileTone.Blue,
        "就医诊疗 看病 医院 体检 治疗 就医 门诊 挂号 挂号费 牙科 doctor clinic hospital"),
    Wellness(R.drawable.aa_cat_wellness, R.string.aa_cat_wellness, TileTone.Green,
        "滋补保健 营养保健 养生 保健 营养品 保健品 维生素 补品 wellness supplements"),
    Pharmacy(R.drawable.aa_cat_pharmacy, R.string.aa_cat_pharmacy, TileTone.Green,
        "药品 药店 药费 药物 买药 西药 中药 药品器械 pharmacy medicine medicines"),
    Sport(R.drawable.aa_cat_sport, R.string.aa_cat_sport, TileTone.Green,
        "运动健身 健身运动 体育运动 运动 体育 篮球 体育健身 sports sport"),
    Gear(R.drawable.aa_cat_gear, R.string.aa_cat_gear, TileTone.Blue,
        "运动器材 健身器材 运动装备 运动用品 体育用品 equipment"),
    Workout(R.drawable.aa_cat_workout, R.string.aa_cat_workout, TileTone.Green,
        "运动服务 健身 健身房 健身服务 运动场地 游泳 gym fitness workout"),
    Home(R.drawable.aa_cat_home, R.string.aa_cat_home, TileTone.Blue,
        "居住生活 家庭生活 住房居家 居家生活 居家 家居 家居日用 住房 居住 房租 租房 物业管理 home rent housing"),
    Shopping(R.drawable.aa_cat_shopping, R.string.aa_cat_shopping, TileTone.Amber,
        "日用百货 日常用品 日用品 百货 购物 买东西 生活用品 日用 生活购物 商品 超市 便利店 超市购物 综合购物 电商 网购 shopping grocery shop"),
    Utilities(R.drawable.aa_cat_utilities, R.string.aa_cat_utilities, TileTone.Blue,
        "水电洗浴 水电燃气 水电煤 水电 水费 电费 燃气费 水电费 洗浴 洗澡 水电煤气 水费电费 utilities water electricity"),
    Laundry(R.drawable.aa_cat_laundry, R.string.aa_cat_laundry, TileTone.Violet,
        "洗衣清洁 洗衣 洗衣费 洗涤 家政 清洁 洗护 保洁 laundry cleaning"),
    Wifi(R.drawable.aa_cat_wifi, R.string.aa_cat_wifi, TileTone.Blue,
        "话费宽带 手机话费 话费 话费流量 流量 充值 通信 宽带 宽带费 通讯费 手机充值 电话费 通讯 通讯网络 网络通讯 网络 网络通信 网费 手机费 wifi internet phone"),
    Study(R.drawable.aa_cat_study, R.string.aa_cat_study, TileTone.Blue,
        "学习教育 教育学习 教育 学习 培训 教育培训 学校 校园 课程 技能培训 education school study"),
    Books(R.drawable.aa_cat_books, R.string.aa_cat_books, TileTone.Green,
        "书籍资料 书籍 图书 教材 书本 买书 文具 图书资料 学习用品 书费 资料 学习资料 books reading"),
    Tuition(R.drawable.aa_cat_tuition, R.string.aa_cat_tuition, TileTone.Violet,
        "学费 报名费 培训费 课程费用 教育费 学杂费 网课 tuition"),
    Exam(R.drawable.aa_cat_exam, R.string.aa_cat_exam, TileTone.Amber,
        "考试报名 考试 报考 考试费 证书 考试费用 认证 exam registration"),
    Digital(R.drawable.aa_cat_digital, R.string.aa_cat_digital, TileTone.Violet,
        "数码科技 数码 电子产品 科技 数码产品 电子数码 数字产品 technology digital electronics"),
    Ai(R.drawable.aa_spark, R.string.aa_cat_ai, TileTone.Violet,
        "ai服务 ai 人工智能 智能服务 模型服务 chatgpt"),
    Devices(R.drawable.aa_cat_devices, R.string.aa_cat_devices, TileTone.Blue,
        "数码设备 数码硬件 电子设备 硬件 电脑 手机 手机电脑 平板 笔记本电脑 computer devices laptop"),
    Accessories(R.drawable.aa_cat_accessories, R.string.aa_cat_accessories, TileTone.Quiet,
        "数码配件 配件 电脑配件 手机配件 耳机 外设 充电器 电子配件 accessories headphones"),
    Software(R.drawable.aa_cat_software, R.string.aa_cat_software, TileTone.Blue,
        "软件服务 订阅服务 应用 软件 软件订阅 数字服务 工具 网络服务 会员 会员订阅 订阅 网盘 服务器 云服务 云计算 域名 subscription subscriptions software apps"),
    Social(R.drawable.aa_cat_social, R.string.aa_cat_social, TileTone.Rose,
        "送礼人情 人情往来 人情社交 社交人情 人情 社交 交际 亲友 人际关系 朋友 人际往来 social friends"),
    Gift(R.drawable.aa_cat_gift, R.string.aa_cat_gift, TileTone.Violet,
        "礼物 礼品 送礼 赠礼 生日礼物 节日礼物 礼物赠送 捐赠 gift gifts"),
    Envelope(R.drawable.aa_cat_envelope, R.string.aa_cat_envelope, TileTone.Rose,
        "红包礼金 人情礼金 收红包 发红包 微信红包 随礼 红包 礼金 压岁钱 红包收入 份子钱 redpacket"),
    Family(R.drawable.aa_cat_family, R.string.aa_cat_family, TileTone.Rose,
        "家庭支持 父母支持 家庭 亲情 家人 家人支持 父母 家庭资助 亲属 family"),
    Allowance(R.drawable.aa_cat_allowance, R.string.aa_cat_allowance, TileTone.Green,
        "生活费 生活补贴 零花钱 零用钱 基本生活费 父母生活费 伙食费 allowance"),
    Support(R.drawable.aa_cat_support, R.string.aa_cat_support, TileTone.Amber,
        "额外资助 资助 资助款 亲友资助 赠予 赠与 额外收入 父母资助 support"),
    Labor(R.drawable.aa_cat_labor, R.string.aa_cat_labor, TileTone.Blue,
        "劳动收入 职业收入 工作收入 劳务收入 劳务报酬 工作 薪酬 劳务费 兼职 兼职收入 职业 实习收入 副业 work jobs freelance"),
    Pay(R.drawable.aa_cat_pay, R.string.aa_cat_pay, TileTone.Green,
        "工资 工资收入 工资薪金 工资薪水 薪酬收入 薪水 基本工资 薪资 薪资收入 月薪 工钱 salary payroll"),
    Scholarship(R.drawable.aa_cat_scholarship, R.string.aa_cat_scholarship, TileTone.Amber,
        "奖助收入 奖学金 奖金 奖励 奖助学金 比赛奖金 得奖 scholarship bonus award"),
    Grant(R.drawable.aa_cat_grant, R.string.aa_cat_grant, TileTone.Green,
        "助学补贴 补贴 补助 助学金 助学 奖助 餐补 津贴 grant grants"),
    Income(R.drawable.aa_cat_income, R.string.aa_cat_income, TileTone.Green,
        "收入 其他收入 收款 进账 入账 转入 存款 income earnings"),
    Profit(R.drawable.aa_cat_profit, R.string.aa_cat_profit, TileTone.Green,
        "理财收益 投资收益 理财收入 利息 理财 投资 利润收益 基金收益 股票收益 投资理财 利息收入 分红 收益 存款利息 investments investment profit interest"),
    Cost(R.drawable.aa_cat_cost, R.string.aa_cat_cost, TileTone.Amber,
        "理财支出 投资支出 手续费 银行手续费 转账手续费 银行服务费 服务费 财务支出 税费 银行费用 保险费 保险 fees fee tax"),
    Refund(R.drawable.aa_cat_refund, R.string.aa_cat_refund, TileTone.Blue,
        "退款退费 退款退货 退款 退费 报销 退货 返还 返现 退回 返款 报销收入 优惠退款 refund refunds reimbursement"),
    Resale(R.drawable.aa_cat_resale, R.string.aa_cat_resale, TileTone.Green,
        "闲置变现 闲置转让 闲置出售 二手交易 二手出售 闲置 闲鱼 变卖 卖闲置 resale"),
    Transfer(R.drawable.aa_transfer, R.string.float_transfer, TileTone.Blue,
        "转账 转出 转入转出 还款 信用卡还款 提现 transfer transfers"),
    Other(R.drawable.aa_cat_other, R.string.aa_cat_other, TileTone.Quiet,
        "其他 其它 其他支出 其它支出 其他消费 杂项 杂费 未分类 未细分 其它消费 uncategorized miscellaneous other others");

    companion object {
        private val byName = buildMap {
            for (item in CategoryIcon.entries) {
                for (alias in item.aliases.split(' ')) put(alias, item)
            }
        }

        fun isGeneric(name: String) = byName[name.lowercase(Locale.ROOT)] == Other

        fun forName(name: String?, parent: String? = null): CategoryIcon {
            val raw = name?.trim().orEmpty()
            val split = raw.indexOfAny(SEPARATORS)
            val child = if (split < 0) raw else raw.substring(split + 1).trim()
            val direct = byName[child.lowercase(Locale.ROOT)]
            if (direct != null && direct != Other) return direct
            val group = parent ?: if (split > 0) raw.substring(0, split) else null
            return group?.let { byName[it.trim().lowercase(Locale.ROOT)] } ?: Other
        }

        fun parent(name: String): String? {
            val split = name.indexOfAny(SEPARATORS)
            return if (split > 0) name.substring(0, split).trim() else null
        }

        fun leaf(name: String): String {
            val split = name.indexOfAny(SEPARATORS)
            return name.substring(split + 1).trim()
        }

        private val SEPARATORS = charArrayOf('-', '/', '／', '→', '›', '>', '＞')
    }
}
