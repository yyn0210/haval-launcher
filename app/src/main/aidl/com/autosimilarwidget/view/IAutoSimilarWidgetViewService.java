/*
 * This file is auto-generated.  DO NOT MODIFY.
 */
package com.autosimilarwidget.view;
public interface IAutoSimilarWidgetViewService extends android.os.IInterface
{
  /** Default implementation for IAutoSimilarWidgetViewService. */
  public static class Default implements com.autosimilarwidget.view.IAutoSimilarWidgetViewService
  {
    @Override public void addSurface(android.view.Surface surface, int type) throws android.os.RemoteException
    {
    }
    @Override public void removedSurface(android.view.Surface surface, int type) throws android.os.RemoteException
    {
    }
    @Override public boolean isMapRunning() throws android.os.RemoteException
    {
      return false;
    }
    @Override public void setWidgetStateControl(com.autosimilarwidget.view.IAutoWidgetStateProvider provider) throws android.os.RemoteException
    {
    }
    @Override public void dispatchTouchEvent(android.view.MotionEvent event) throws android.os.RemoteException
    {
    }
    @Override
    public android.os.IBinder asBinder() {
      return null;
    }
  }
  /** Local-side IPC implementation stub class. */
  public static abstract class Stub extends android.os.Binder implements com.autosimilarwidget.view.IAutoSimilarWidgetViewService
  {
    private static final java.lang.String DESCRIPTOR = "com.autosimilarwidget.view.IAutoSimilarWidgetViewService";
    /** Construct the stub at attach it to the interface. */
    public Stub()
    {
      this.attachInterface(this, DESCRIPTOR);
    }
    /**
     * Cast an IBinder object into an com.autosimilarwidget.view.IAutoSimilarWidgetViewService interface,
     * generating a proxy if needed.
     */
    public static com.autosimilarwidget.view.IAutoSimilarWidgetViewService asInterface(android.os.IBinder obj)
    {
      if ((obj==null)) {
        return null;
      }
      android.os.IInterface iin = obj.queryLocalInterface(DESCRIPTOR);
      if (((iin!=null)&&(iin instanceof com.autosimilarwidget.view.IAutoSimilarWidgetViewService))) {
        return ((com.autosimilarwidget.view.IAutoSimilarWidgetViewService)iin);
      }
      return new com.autosimilarwidget.view.IAutoSimilarWidgetViewService.Stub.Proxy(obj);
    }
    @Override public android.os.IBinder asBinder()
    {
      return this;
    }
    @Override public boolean onTransact(int code, android.os.Parcel data, android.os.Parcel reply, int flags) throws android.os.RemoteException
    {
      java.lang.String descriptor = DESCRIPTOR;
      switch (code)
      {
        case INTERFACE_TRANSACTION:
        {
          reply.writeString(descriptor);
          return true;
        }
        case TRANSACTION_addSurface:
        {
          data.enforceInterface(descriptor);
          android.view.Surface _arg0;
          if ((0!=data.readInt())) {
            _arg0 = android.view.Surface.CREATOR.createFromParcel(data);
          }
          else {
            _arg0 = null;
          }
          int _arg1;
          _arg1 = data.readInt();
          this.addSurface(_arg0, _arg1);
          reply.writeNoException();
          return true;
        }
        case TRANSACTION_removedSurface:
        {
          data.enforceInterface(descriptor);
          android.view.Surface _arg0;
          if ((0!=data.readInt())) {
            _arg0 = android.view.Surface.CREATOR.createFromParcel(data);
          }
          else {
            _arg0 = null;
          }
          int _arg1;
          _arg1 = data.readInt();
          this.removedSurface(_arg0, _arg1);
          reply.writeNoException();
          return true;
        }
        case TRANSACTION_isMapRunning:
        {
          data.enforceInterface(descriptor);
          boolean _result = this.isMapRunning();
          reply.writeNoException();
          reply.writeInt(((_result)?(1):(0)));
          return true;
        }
        case TRANSACTION_setWidgetStateControl:
        {
          data.enforceInterface(descriptor);
          com.autosimilarwidget.view.IAutoWidgetStateProvider _arg0;
          _arg0 = com.autosimilarwidget.view.IAutoWidgetStateProvider.Stub.asInterface(data.readStrongBinder());
          this.setWidgetStateControl(_arg0);
          reply.writeNoException();
          return true;
        }
        case TRANSACTION_dispatchTouchEvent:
        {
          data.enforceInterface(descriptor);
          android.view.MotionEvent _arg0;
          if ((0!=data.readInt())) {
            _arg0 = android.view.MotionEvent.CREATOR.createFromParcel(data);
          }
          else {
            _arg0 = null;
          }
          this.dispatchTouchEvent(_arg0);
          reply.writeNoException();
          return true;
        }
        default:
        {
          return super.onTransact(code, data, reply, flags);
        }
      }
    }
    private static class Proxy implements com.autosimilarwidget.view.IAutoSimilarWidgetViewService
    {
      private android.os.IBinder mRemote;
      Proxy(android.os.IBinder remote)
      {
        mRemote = remote;
      }
      @Override public android.os.IBinder asBinder()
      {
        return mRemote;
      }
      public java.lang.String getInterfaceDescriptor()
      {
        return DESCRIPTOR;
      }
      @Override public void addSurface(android.view.Surface surface, int type) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          if ((surface!=null)) {
            _data.writeInt(1);
            surface.writeToParcel(_data, 0);
          }
          else {
            _data.writeInt(0);
          }
          _data.writeInt(type);
          boolean _status = mRemote.transact(Stub.TRANSACTION_addSurface, _data, _reply, 0);
          if (!_status && getDefaultImpl() != null) {
            getDefaultImpl().addSurface(surface, type);
            return;
          }
          _reply.readException();
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
      }
      @Override public void removedSurface(android.view.Surface surface, int type) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          if ((surface!=null)) {
            _data.writeInt(1);
            surface.writeToParcel(_data, 0);
          }
          else {
            _data.writeInt(0);
          }
          _data.writeInt(type);
          boolean _status = mRemote.transact(Stub.TRANSACTION_removedSurface, _data, _reply, 0);
          if (!_status && getDefaultImpl() != null) {
            getDefaultImpl().removedSurface(surface, type);
            return;
          }
          _reply.readException();
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
      }
      @Override public boolean isMapRunning() throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        boolean _result;
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          boolean _status = mRemote.transact(Stub.TRANSACTION_isMapRunning, _data, _reply, 0);
          if (!_status && getDefaultImpl() != null) {
            return getDefaultImpl().isMapRunning();
          }
          _reply.readException();
          _result = (0!=_reply.readInt());
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
        return _result;
      }
      @Override public void setWidgetStateControl(com.autosimilarwidget.view.IAutoWidgetStateProvider provider) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          _data.writeStrongBinder((((provider!=null))?(provider.asBinder()):(null)));
          boolean _status = mRemote.transact(Stub.TRANSACTION_setWidgetStateControl, _data, _reply, 0);
          if (!_status && getDefaultImpl() != null) {
            getDefaultImpl().setWidgetStateControl(provider);
            return;
          }
          _reply.readException();
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
      }
      @Override public void dispatchTouchEvent(android.view.MotionEvent event) throws android.os.RemoteException
      {
        android.os.Parcel _data = android.os.Parcel.obtain();
        android.os.Parcel _reply = android.os.Parcel.obtain();
        try {
          _data.writeInterfaceToken(DESCRIPTOR);
          if ((event!=null)) {
            _data.writeInt(1);
            event.writeToParcel(_data, 0);
          }
          else {
            _data.writeInt(0);
          }
          boolean _status = mRemote.transact(Stub.TRANSACTION_dispatchTouchEvent, _data, _reply, 0);
          if (!_status && getDefaultImpl() != null) {
            getDefaultImpl().dispatchTouchEvent(event);
            return;
          }
          _reply.readException();
        }
        finally {
          _reply.recycle();
          _data.recycle();
        }
      }
      public static com.autosimilarwidget.view.IAutoSimilarWidgetViewService sDefaultImpl;
    }
    static final int TRANSACTION_addSurface = (android.os.IBinder.FIRST_CALL_TRANSACTION + 0);
    static final int TRANSACTION_removedSurface = (android.os.IBinder.FIRST_CALL_TRANSACTION + 1);
    static final int TRANSACTION_isMapRunning = (android.os.IBinder.FIRST_CALL_TRANSACTION + 2);
    static final int TRANSACTION_setWidgetStateControl = (android.os.IBinder.FIRST_CALL_TRANSACTION + 3);
    static final int TRANSACTION_dispatchTouchEvent = (android.os.IBinder.FIRST_CALL_TRANSACTION + 4);
    public static boolean setDefaultImpl(com.autosimilarwidget.view.IAutoSimilarWidgetViewService impl) {
      // Only one user of this interface can use this function
      // at a time. This is a heuristic to detect if two different
      // users in the same process use this function.
      if (Stub.Proxy.sDefaultImpl != null) {
        throw new IllegalStateException("setDefaultImpl() called twice");
      }
      if (impl != null) {
        Stub.Proxy.sDefaultImpl = impl;
        return true;
      }
      return false;
    }
    public static com.autosimilarwidget.view.IAutoSimilarWidgetViewService getDefaultImpl() {
      return Stub.Proxy.sDefaultImpl;
    }
  }
  public void addSurface(android.view.Surface surface, int type) throws android.os.RemoteException;
  public void removedSurface(android.view.Surface surface, int type) throws android.os.RemoteException;
  public boolean isMapRunning() throws android.os.RemoteException;
  public void setWidgetStateControl(com.autosimilarwidget.view.IAutoWidgetStateProvider provider) throws android.os.RemoteException;
  public void dispatchTouchEvent(android.view.MotionEvent event) throws android.os.RemoteException;
}
