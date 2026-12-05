package tv.relay.player;

import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;

/** Link the actual dialog controls after Android has installed the dialog buttons. */
final class SourceFormKeys {
    static void prepare(LinearLayout form, EditText field) {
        field.setId(View.generateViewId());
        field.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewDetachedFromWindow(View v) {}
            public void onViewAttachedToWindow(View v) {
                field.post(() -> link(form,field));
            }
        });
    }
    private static void link(LinearLayout form, EditText field) {
        int i=form.indexOfChild(field);
        View prev=i>0?form.getChildAt(i-1):null;
        View next=i+1<form.getChildCount()?form.getChildAt(i+1):field.getRootView().findViewById(android.R.id.button1);
        if(next==null)return;
        if(prev!=null)field.setNextFocusUpId(prev.getId());
        field.setNextFocusDownId(next.getId());
        field.setNextFocusForwardId(next.getId());
        boolean last=!(next instanceof EditText);
        if(last){
            next.setFocusableInTouchMode(true);
            next.setNextFocusUpId(field.getId());
        }
        int action=last?EditorInfo.IME_ACTION_DONE:EditorInfo.IME_ACTION_NEXT;
        field.setImeOptions(action | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setOnKeyListener((v,key,e)->{
            View target=key==KeyEvent.KEYCODE_DPAD_DOWN?next:key==KeyEvent.KEYCODE_DPAD_UP?prev:null;
            if(target==null)return false;
            if(e.getAction()==KeyEvent.ACTION_DOWN && e.getRepeatCount()==0)target.requestFocus();
            return true;
        });
        field.setOnEditorActionListener((v,id,e)->{
            if(id!=action && id!=EditorInfo.IME_ACTION_NEXT && id!=EditorInfo.IME_ACTION_DONE)return false;
            next.requestFocus();
            if(last)((InputMethodManager)field.getContext().getSystemService(Context.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(field.getWindowToken(),0);
            return true;
        });
    }
}
