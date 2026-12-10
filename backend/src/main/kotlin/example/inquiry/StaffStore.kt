package example.inquiry

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository

/** 使う人。 */
data class Staff(val id: Long, val name: String, val manager: Boolean)

/** 使う人の名前の置き場。 */
interface StaffStore {
    /** 席の順（店長が先頭）。 */
    fun list(): List<Staff>

    /** 空いている席に足す。5 人いれば false。同じ名前は、DuplicateKeyException。 */
    fun add(name: String): Boolean

    /** 無ければ false。同じ名前は、DuplicateKeyException。 */
    fun rename(id: Long, name: String): Boolean

    /** 店長は消さない。消せたら true。 */
    fun delete(id: Long): Boolean
}

@Repository
class JdbcStaffStore(private val jdbc: JdbcClient) : StaffStore {
    override fun list(): List<Staff> =
        jdbc.sql("SELECT id, name, slot FROM staff ORDER BY slot")
            .query { rs, _ -> Staff(rs.getLong("id"), rs.getString("name"), rs.getInt("slot") == MANAGER_SLOT) }
            .list()

    override fun add(name: String): Boolean {
        val taken = jdbc.sql("SELECT slot FROM staff").query(Int::class.java).list().toSet()
        val slot = (MANAGER_SLOT + 1..MAX).firstOrNull { it !in taken } ?: return false
        // 同時に足して同じ席になった時は、DB の決まり（席は重ならない）で後の方が失敗する
        return jdbc.sql("INSERT INTO staff (slot, name) VALUES (:slot, :name)")
            .param("slot", slot)
            .param("name", name)
            .update() == 1
    }

    override fun rename(id: Long, name: String): Boolean =
        jdbc.sql("UPDATE staff SET name = :name WHERE id = :id")
            .param("name", name)
            .param("id", id)
            .update() == 1

    override fun delete(id: Long): Boolean =
        jdbc.sql("DELETE FROM staff WHERE id = :id AND slot <> :manager")
            .param("id", id)
            .param("manager", MANAGER_SLOT)
            .update() == 1

    companion object {
        const val MANAGER_SLOT = 1
        const val MAX = 5
    }
}
