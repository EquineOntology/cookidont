package app.cookidont

import android.app.Application
import app.cookidont.data.Cookidoo
import app.cookidont.data.Shopping
import app.cookidont.data.TokenStore

/** One list and one login for the screen and the background job: both write the same files. */
class CookidontApp : Application() {
    val cookidoo by lazy { Cookidoo(TokenStore(this)) }
    val shopping by lazy { Shopping(this, cookidoo) }
}
